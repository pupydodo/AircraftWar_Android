package edu.hitsz.network.lan;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.channels.SelectionKey;
import java.nio.channels.Selector;
import java.nio.channels.SocketChannel;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Objects;

/** 一条 TCP 连接用一个后台线程串行读写和回调，调用方只向有界队列提交完整消息。 */
public final class LanConnection implements AutoCloseable {
    public interface Listener {
        void onOpen(LanConnection peer);
        void onMessage(LanConnection peer, String line);
        void onClosed(LanConnection peer);
    }

    @FunctionalInterface
    public interface SocketBinder {
        void bind(Socket socket) throws IOException;
    }

    private static final int MAX_LINE = 64 * 1024;
    private static final int MAX_PENDING = 64;
    private static final int PING_INTERVAL_MS = 5000;
    private static final int IDLE_TIMEOUT_MS = 15000;
    private static final int CONNECT_TIMEOUT_MS = 5000;
    private static final int FINISH_TIMEOUT_MS = 3000;
    private static final String PING = "{\"type\":\"PING\"}";
    private static final String PONG = "{\"type\":\"PONG\"}";
    private record Packet(ByteBuffer bytes, boolean frame, boolean last) {}

    private final Listener listener;
    private final LanServer owner;
    private final ArrayDeque<Packet> pending = new ArrayDeque<>();
    private volatile InetAddress localAddress;
    private volatile InetAddress remoteAddress;
    private volatile Selector selector;
    private volatile boolean closed;
    private volatile long finishDeadline;

    LanConnection(Listener listener, LanServer owner) {
        this.listener = Objects.requireNonNull(listener);
        this.owner = owner;
    }

    /** 异步建连。失败或主动取消也会回调一次 onClosed。 */
    public static LanConnection connect(InetAddress address, int port, Listener listener) {
        return connect(address, port, listener, null);
    }

    /** 多网卡环境可传入 Network::bindSocket，确保连接走发现房间的网络。 */
    public static LanConnection connect(InetAddress address, int port, Listener listener, SocketBinder binder) {
        LanConnection peer = new LanConnection(listener, null);
        peer.start(null, new InetSocketAddress(Objects.requireNonNull(address), port), binder);
        return peer;
    }

    void start(SocketChannel incoming, InetSocketAddress target, SocketBinder binder) {
        new Thread(() -> run(incoming, target, binder), "AircraftWar-LAN").start();
    }

    public InetAddress remoteAddress() {
        return remoteAddress;
    }

    public InetAddress localAddress() {
        return localAddress;
    }

    public void send(String line) {
        enqueue(line, false, false);
    }

    /** 只合并连续且还未开始写出的快照，不跨越暂停、恢复等控制消息。 */
    public void sendFrame(String line) {
        enqueue(line, true, false);
    }

    /** 在已排队的消息之后发出最后一行，再关闭连接。 */
    public void finish(String finalLine) {
        enqueue(finalLine, false, true);
    }

    private synchronized void enqueue(String line, boolean frame, boolean last) {
        if (closed || finishDeadline != 0) {
            return;
        }
        if (frame && !pending.isEmpty() && pending.getLast().frame()) {
            pending.removeLast();
        }
        if ((!last && pending.size() >= MAX_PENDING) || line.length() > MAX_LINE
                || line.indexOf('\n') >= 0 || line.indexOf('\r') >= 0) {
            close();
            return;
        }
        byte[] bytes = (line + "\n").getBytes(StandardCharsets.UTF_8);
        if (bytes.length > MAX_LINE + 1) {
            close();
            return;
        }
        pending.addLast(new Packet(ByteBuffer.wrap(bytes), frame, last));
        if (last) {
            finishDeadline = now() + FINISH_TIMEOUT_MS;
        }
        wake();
    }

    @Override
    public synchronized void close() {
        closed = true;
        pending.clear();
        wake();
    }

    synchronized void stopWithServer() {
        if (finishDeadline == 0) {
            close();
        }
    }

    private void wake() {
        Selector io = selector;
        if (io != null) {
            io.wakeup();
        }
    }

    private void run(SocketChannel incoming, InetSocketAddress target, SocketBinder binder) {
        try (SocketChannel socket = incoming == null ? SocketChannel.open() : incoming;
             Selector io = Selector.open()) {
            selector = io;
            if (!closed && binder != null) {
                binder.bind(socket.socket());
            }
            if (closed) {
                return;
            }
            socket.configureBlocking(false);
            socket.socket().setTcpNoDelay(true);
            SelectionKey key = socket.register(io, SelectionKey.OP_CONNECT);
            if (target != null && !socket.connect(target)) {
                long deadline = now() + CONNECT_TIMEOUT_MS;
                while (!socket.finishConnect()) {
                    if (closed || now() >= deadline) {
                        return;
                    }
                    io.select(500);
                    io.selectedKeys().clear();
                }
            }
            if (!closed) {
                localAddress = socket.socket().getLocalAddress();
                remoteAddress = socket.socket().getInetAddress();
                listener.onOpen(this);
                exchange(socket, io, key);
            }
        } catch (IOException | SecurityException ignored) {
            // 建连失败、网络权限被拒绝及运行中断线统一交给 onClosed 处理。
        } finally {
            selector = null;
            close();
            if (owner != null) {
                owner.remove(this);
            }
            listener.onClosed(this);
        }
    }

    private void exchange(SocketChannel socket, Selector io, SelectionKey key) throws IOException {
        ByteBuffer input = ByteBuffer.allocate(MAX_LINE + 1);
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder();
        Packet writing = null;
        long received = now();
        long sent = received;
        while (!closed) {
            long time = now();
            long deadline = finishDeadline != 0 ? finishDeadline : Math.min(received, sent) + IDLE_TIMEOUT_MS;
            if (time >= deadline) {
                return;
            }
            if (writing == null) {
                synchronized (this) {
                    if (pending.isEmpty() && time - sent >= PING_INTERVAL_MS) {
                        send(PING);
                    }
                    writing = pending.pollFirst();
                }
            }
            int read = finishDeadline == 0 ? SelectionKey.OP_READ : 0;
            key.interestOps(read | (writing == null ? 0 : SelectionKey.OP_WRITE));
            if (io.select(1000) == 0) {
                continue;
            }
            io.selectedKeys().clear();
            if (key.isReadable() && finishDeadline == 0) {
                int previous = input.position();
                if (socket.read(input) < 0) {
                    return;
                }
                if (consumeLines(input, previous, decoder)) {
                    received = now();
                }
                if (!input.hasRemaining() && finishDeadline == 0) {
                    return;
                }
            }
            if (key.isWritable() && writing != null && !closed) {
                if (socket.write(writing.bytes()) > 0) {
                    sent = now();
                }
                if (!writing.bytes().hasRemaining()) {
                    if (writing.last()) {
                        return;
                    }
                    writing = null;
                }
            }
        }
    }

    /** TCP 可以拆开一行或一次交付多行。只扫描新字节，将不完整的行留到下次。 */
    private boolean consumeLines(ByteBuffer input, int previous, CharsetDecoder decoder) throws IOException {
        int start = 0;
        for (int i = previous; i < input.position(); i++) {
            if (input.get(i) != '\n') {
                continue;
            }
            if (closed || finishDeadline != 0) {
                break;
            }
            int end = i > start && input.get(i - 1) == '\r' ? i - 1 : i;
            String line = decoder.decode(ByteBuffer.wrap(input.array(), start, end - start)).toString();
            switch (line) {
                case PING -> send(PONG);
                case PONG -> { }
                default -> listener.onMessage(this, line);
            }
            start = i + 1;
        }
        if (start == 0) {
            return false;
        }
        input.flip().position(start);
        input.compact();
        return true;
    }

    private static long now() {
        return System.nanoTime() / 1_000_000;
    }
}
