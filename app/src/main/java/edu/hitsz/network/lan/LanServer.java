package edu.hitsz.network.lan;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.channels.ServerSocketChannel;
import java.nio.channels.SocketChannel;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/** 在工作线程构造，由系统分配空闲端口。房间、身份和游戏消息均由上层处理。 */
public final class LanServer implements AutoCloseable {
    private static final int MAX_PEERS = 12;
    private final ServerSocketChannel server;
    private final Set<LanConnection> peers = new HashSet<>();
    private final int port;

    public LanServer(InetAddress bindAddress, LanConnection.Listener listener) throws IOException {
        Objects.requireNonNull(listener);
        server = ServerSocketChannel.open();
        try {
            server.bind(new InetSocketAddress(bindAddress, 0), MAX_PEERS);
            port = server.socket().getLocalPort();
        } catch (IOException | RuntimeException failure) {
            server.close();
            throw failure;
        }
        new Thread(() -> accept(listener), "AircraftWar-LAN-Accept").start();
    }

    public int port() {
        return port;
    }

    private void accept(LanConnection.Listener listener) {
        try {
            while (server.isOpen()) {
                SocketChannel incoming = server.accept();
                synchronized (this) {
                    if (!server.isOpen() || peers.size() >= MAX_PEERS) {
                        incoming.close();
                        continue;
                    }
                    LanConnection peer = new LanConnection(listener, this);
                    peers.add(peer);
                    peer.start(incoming, null, null);
                }
            }
        } catch (IOException | SecurityException ignored) {
            // 关闭监听端口也会唤醒阻塞在 accept 的线程。
        } finally {
            close();
        }
    }

    synchronized void remove(LanConnection peer) {
        peers.remove(peer);
    }

    /** 停止接受新连接。已调用 finish 的连接会自行写完最后一行再关闭。 */
    @Override
    public synchronized void close() {
        try {
            server.close();
        } catch (IOException ignored) {
            // 仍需关闭已接入的连接。
        }
        for (LanConnection peer : peers) {
            peer.stopWithServer();
        }
    }
}
