package edu.hitsz.network;

import android.net.Network;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.InetAddress;

import edu.hitsz.application.Difficulty;
import edu.hitsz.application.GameSnapshot;
import edu.hitsz.network.lan.LanConnection;
import edu.hitsz.network.lan.LanRoom;

/** 只读观战连接。握手和帧解析在 TCP 工作线程，页面回调在主线程。 */
public final class SpectateClient implements LanConnection.Listener, AutoCloseable {
    public interface Listener {
        void onReady(String name, Difficulty difficulty, boolean paused);
        void onFrame(GameSnapshot frame);
        void onPaused(boolean paused);
        void onEnd(int score);
        void onHostLeft();
        void onError(String code);
    }

    private static final Object FRAME = new Object();
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable timeout = () -> fail("TIMEOUT");
    private final LanConnection connection;
    private volatile boolean closed;
    private boolean joined;
    private long lastSeq;

    public SpectateClient(InetAddress address, int port, Network network, Listener listener) {
        this.listener = listener;
        main.postDelayed(timeout, 8000);
        connection = LanConnection.connect(address, port, this,
                network == null ? null : network::bindSocket);
    }

    @Override
    public void onOpen(LanConnection peer) {
        peer.send(LanRoom.join(LanRoom.Role.SPECTATOR));
    }

    @Override
    public void onMessage(LanConnection peer, String line) {
        if (closed) {
            return;
        }
        try {
            JSONObject message = new JSONObject(line);
            String type = message.getString("type");
            if ("ERROR".equals(type)) {
                fail(message.getString("code"));
            } else if (!joined) {
                acceptRoom(message);
            } else {
                switch (type) {
                    case "FRAME" -> {
                        GameSnapshot frame = GameSnapshot.fromJson(message);
                        if (frame.seq() > lastSeq) {
                            lastSeq = frame.seq();
                            main.removeCallbacksAndMessages(FRAME);
                            post(() -> listener.onFrame(frame), FRAME);
                        }
                    }
                    case "PAUSE", "RESUME" -> post(() -> listener.onPaused("PAUSE".equals(type)), null);
                    case "END" -> {
                        int score = message.getInt("score");
                        if (score < 0) {
                            throw new JSONException("Invalid score");
                        }
                        finish(() -> listener.onEnd(score));
                    }
                    case "CLOSED" -> finish(listener::onHostLeft);
                    default -> fail("INVALID_MESSAGE");
                }
            }
        } catch (JSONException | IllegalArgumentException error) {
            fail("INVALID_MESSAGE");
        }
    }

    private void acceptRoom(JSONObject message) throws JSONException {
        if (!"JOINED".equals(message.getString("type"))
                || !LanRoom.Role.SPECTATOR.name().equals(message.getString("role"))
                || message.getInt("version") != LanRoom.Role.SPECTATOR.version) {
            fail("VERSION_MISMATCH");
            return;
        }
        String name = message.getString("name");
        String status = message.getString("status");
        Difficulty mode = Difficulty.valueOf(message.getString("difficulty"));
        if (name.isEmpty() || name.length() > 64 || name.contains("\n") || name.contains("\r")
                || !("WAITING".equals(status) || "LIVE".equals(status) || "PAUSED".equals(status))) {
            throw new JSONException("Invalid room");
        }
        joined = true;
        main.removeCallbacks(timeout);
        post(() -> listener.onReady(name, mode, "PAUSED".equals(status)), null);
    }

    @Override
    public void onClosed(LanConnection peer) {
        fail("DISCONNECTED");
    }

    private void fail(String code) {
        finish(() -> listener.onError(code));
    }

    // 确保 END / CLOSED 先于 TCP 断开回调生效，离开页面后丢弃旧连接的消息。
    private void finish(Runnable callback) {
        post(() -> {
            close();
            callback.run();
        }, null);
    }

    private void post(Runnable callback, Object token) {
        main.postDelayed(() -> {
            if (!closed) {
                callback.run();
            }
        }, token, 0);
    }

    @Override
    public void close() {
        closed = true;
        main.removeCallbacksAndMessages(null);
        connection.close();
    }
}
