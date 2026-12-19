package edu.hitsz.network.lan;

import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

/** 真实 TCP 回环测试，无需 Android 模拟器或外部服务器。 */
public class LanConnectionTest {
    private static final InetAddress LOCAL = InetAddress.getLoopbackAddress();
    private static final String PAUSE = "{\"type\":\"PAUSE\"}";
    private static final String END = "{\"type\":\"END\",\"score\":90}";

    @Test
    public void routesMultiplePeersAndDrainsTerminalMessagesBeforeServerStops() throws Exception {
        Events host = new Events();
        Events first = new Events();
        Events second = new Events();
        AtomicReference<Thread> binding = new AtomicReference<>();
        try (LanServer server = new LanServer(LOCAL, host);
             LanConnection a = LanConnection.connect(LOCAL, server.port(), first, socket -> {
                 binding.set(Thread.currentThread());
                 socket.bind(new InetSocketAddress(LOCAL, 0));
             })) {
            assertSame(a, take(first.opened));
            assertNotNull(binding.get());
            assertNotSame(Thread.currentThread(), binding.get());
            LanConnection x = take(host.opened);
            assertEquals(LOCAL, x.remoteAddress());
            assertEquals(LOCAL, a.remoteAddress());
            assertEquals(LOCAL, x.localAddress());
            assertEquals(LOCAL, a.localAddress());
            try (LanConnection b = LanConnection.connect(LOCAL, server.port(), second)) {
                assertSame(b, take(second.opened));
                LanConnection y = take(host.opened);
                a.send(PAUSE);
                assertEquals(new Message(x, PAUSE), take(host.messages));
                x.send(PAUSE);
                x.finish(END);
                y.finish(END);
                server.close();
                assertEquals(new Message(a, PAUSE), take(first.messages));
                assertEquals(new Message(a, END), take(first.messages));
                assertEquals(new Message(b, END), take(second.messages));
                assertSame(a, take(first.closed));
                assertSame(b, take(second.closed));
                assertTrue(second.messages.isEmpty());
            }
            Events rejected = new Events();
            try (LanConnection retry = LanConnection.connect(LOCAL, server.port(), rejected)) {
                assertSame(retry, take(rejected.closed));
                assertTrue(rejected.opened.isEmpty());
            }
        }
    }

    @Test
    public void collapsesPendingFramesWithoutReorderingControlLines() throws Exception {
        Events host = new Events() {
            @Override
            public void onOpen(LanConnection peer) {
                // 在读写循环开始前制造积压，确保测试不依赖调度速度。
                for (int i = 1; i <= 300; i++) {
                    peer.sendFrame("{\"seq\":" + i + "}");
                }
                peer.send(PAUSE);
                peer.sendFrame("{\"seq\":301}");
                peer.finish(END);
                peer.send(PAUSE);
            }
        };
        Events events = new Events();
        try (LanServer server = new LanServer(LOCAL, host);
             LanConnection client = LanConnection.connect(LOCAL, server.port(), events)) {
            assertEquals(new Message(client, "{\"seq\":300}"), take(events.messages));
            assertEquals(new Message(client, PAUSE), take(events.messages));
            assertEquals(new Message(client, "{\"seq\":301}"), take(events.messages));
            assertEquals(new Message(client, END), take(events.messages));
            assertSame(client, take(events.closed));
            assertTrue(events.messages.isEmpty());
        }
    }

    @Test
    public void readsSplitUtf8AndMultipleLinesAndHandlesHeartbeatsInternally() throws Exception {
        Events events = new Events();
        try (LanServer server = new LanServer(LOCAL, events);
             Socket raw = new Socket(LOCAL, server.port())) {
            raw.setSoTimeout(3000);
            LanConnection peer = take(events.opened);
            String first = "{\"name\":\"飞机\"}";
            byte[] data = (first + "\r\n{\"type\":\"PING\"}\n{\"type\":\"PONG\"}\n"
                    + PAUSE + "\n").getBytes(StandardCharsets.UTF_8);
            int split = first.indexOf('飞') + 1;
            raw.getOutputStream().write(data, 0, split);
            raw.getOutputStream().write(data, split, data.length - split);
            assertEquals(new Message(peer, first), take(events.messages));
            assertEquals(new Message(peer, PAUSE), take(events.messages));
            BufferedReader reader = new BufferedReader(new InputStreamReader(raw.getInputStream(),
                    StandardCharsets.UTF_8));
            assertEquals("{\"type\":\"PONG\"}", reader.readLine());
            assertTrue(events.messages.isEmpty());
        }
    }

    @Test
    public void enforcesByteLimitBeforeDelimiterAndRejectsInvalidUtf8() throws Exception {
        String exact = "\"" + "界".repeat(21844) + "ab\"";
        assertEquals(65536, exact.getBytes(StandardCharsets.UTF_8).length);
        Events events = new Events();
        try (LanServer server = new LanServer(LOCAL, events)) {
            try (Socket raw = new Socket(LOCAL, server.port())) {
                LanConnection peer = take(events.opened);
                raw.getOutputStream().write((exact + "\n").getBytes(StandardCharsets.UTF_8));
                assertEquals(new Message(peer, exact), take(events.messages));
                raw.getOutputStream().write((exact + "x").getBytes(StandardCharsets.UTF_8));
                assertSame(peer, take(events.closed));
            }
            try (Socket raw = new Socket(LOCAL, server.port())) {
                LanConnection peer = take(events.opened);
                raw.getOutputStream().write(new byte[]{(byte) 0xc3, '(', '\n'});
                assertSame(peer, take(events.closed));
            }
            assertTrue(events.messages.isEmpty());
        }
    }

    @Test
    public void cancellingBeforeConnectAndFailedBindingReportOneCloseEach() throws Exception {
        Events host = new Events();
        Events client = new Events();
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        try (LanServer server = new LanServer(LOCAL, host)) {
            LanConnection pending = LanConnection.connect(LOCAL, server.port(), client, socket -> {
                entered.countDown();
                try {
                    if (!release.await(3, TimeUnit.SECONDS)) {
                        throw new IOException("Binding timed out");
                    }
                } catch (InterruptedException interrupted) {
                    throw new IOException(interrupted);
                }
            });
            assertTrue(entered.await(3, TimeUnit.SECONDS));
            pending.close();
            release.countDown();
            assertSame(pending, take(client.closed));
            LanConnection failed = LanConnection.connect(LOCAL, server.port(), client, socket -> {
                throw new IOException("No network");
            });
            assertSame(failed, take(client.closed));
            assertTrue(client.closed.isEmpty());
            assertTrue(client.opened.isEmpty());
            assertTrue(host.opened.isEmpty());
        }
    }

    @Test
    public void boundsConcurrentConnectionsAndReusesVacatedSlot() throws Exception {
        Events host = new Events();
        List<Socket> clients = new ArrayList<>();
        try (LanServer server = new LanServer(null, host)) {
            for (int i = 0; i < 12; ++i) {
                clients.add(new Socket(LOCAL, server.port()));
                assertEquals(LOCAL, take(host.opened).localAddress());
            }
            try (Socket overflow = new Socket(LOCAL, server.port())) {
                overflow.setSoTimeout(3000);
                assertEquals(-1, overflow.getInputStream().read());
            }
            assertTrue(host.opened.isEmpty());
            clients.get(0).close();
            take(host.closed);
            clients.add(new Socket(LOCAL, server.port()));
            take(host.opened);
            server.close();
            for (int i = 0; i < 12; ++i) {
                take(host.closed);
            }
        } finally {
            for (Socket socket : clients) {
                socket.close();
            }
        }
    }

    private static <T> T take(BlockingQueue<T> queue) throws InterruptedException {
        T event = queue.poll(3, TimeUnit.SECONDS);
        assertNotNull("Timed out waiting for LAN event", event);
        return event;
    }

    private record Message(LanConnection peer, String line) {}

    private static class Events implements LanConnection.Listener {
        final BlockingQueue<LanConnection> opened = new LinkedBlockingQueue<>();
        final BlockingQueue<LanConnection> closed = new LinkedBlockingQueue<>();
        final BlockingQueue<Message> messages = new LinkedBlockingQueue<>();

        @Override public void onOpen(LanConnection peer) { opened.add(peer); }
        @Override public void onMessage(LanConnection peer, String line) { messages.add(new Message(peer, line)); }
        @Override public void onClosed(LanConnection peer) { closed.add(peer); }
    }
}
