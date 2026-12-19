package edu.hitsz.network.lan;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.InetAddress;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import edu.hitsz.application.Difficulty;

/**
 * 每端每局一个会话。连接线程只投递事件，所有状态变更、公开操作和界面回调
 * 在同一个串行执行器上处理（Android 使用主线程），无需跨线程访问游戏对象。
 */
public final class BattleSession implements LanRoom.BattleHandler, LanConnection.Listener, AutoCloseable {
    public interface Listener {
        void onJoined(String name, Difficulty difficulty);
        void onReady(boolean ready);
        void onBattleStart();
        void onOpponent(int score, boolean finished);
        void onResult(int mine, int opponent);
        void onError(String code);
    }

    private enum Phase { LOBBY, READY, PLAYING, CLOSED }

    private final boolean host;
    private final Executor events;
    private final Listener listener;
    private final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1);
    private ScheduledFuture<?> deadline;
    private Phase phase = Phase.LOBBY;
    private LanConnection peer;
    private int mine;
    private int opponent;
    private boolean myDone;
    private boolean opponentDone;

    public BattleSession(boolean host, Executor events, Listener listener) {
        this.host = host;
        this.events = events;
        this.listener = listener;
        timer.setRemoveOnCancelPolicy(true);
    }

    /** 客机使用和观战相同的 TCP 传输及 JOIN 握手，选择 PLAYER 身份。 */
    public void connect(InetAddress address, int port, LanConnection.SocketBinder binder) {
        if (host || peer != null || phase != Phase.LOBBY) {
            throw new IllegalStateException("Not a new guest session");
        }
        peer = LanConnection.connect(address, port, this, binder);
        expectReply(peer);
    }

    @Override public void onOpen(LanConnection connection) {
        connection.send(LanRoom.join(LanRoom.Role.PLAYER));
    }

    @Override public void onMessage(LanConnection connection, String line) {
        try {
            JSONObject message = new JSONObject(line);
            events.execute(() -> receive(connection, message));
        } catch (JSONException invalid) {
            connection.close();
        }
    }

    @Override public void onClosed(LanConnection connection) {
        events.execute(() -> {
            if (peer == connection) {
                fail(phase == Phase.LOBBY ? "JOIN_FAILED" : "DISCONNECTED");
            }
        });
    }

    /** 房主侧由 LanRoom 串行通知入座、消息和离席。开局前允许更换对手。 */
    @Override public void onPlayerJoined(LanConnection player) {
        events.execute(() -> {
            if (phase != Phase.LOBBY || peer != null) {
                player.close();
                return;
            }
            peer = player;
            expectReply(player);
        });
    }

    @Override public void onPlayerMessage(LanConnection player, JSONObject message) {
        events.execute(() -> receive(player, message));
    }

    @Override public void onPlayerLeft() {
        events.execute(() -> {
            if (phase == Phase.PLAYING) {
                fail("DISCONNECTED");
            } else if (phase != Phase.CLOSED) {
                cancelDeadline();
                peer = null;
                phase = Phase.LOBBY;
                listener.onReady(false);
            }
        });
    }

    private void receive(LanConnection sender, JSONObject message) {
        if (peer != sender || phase == Phase.CLOSED) {
            return;
        }
        String type = message.optString("type");
        if (!host && "ERROR".equals(type)) {
            fail(message.optString("code", "INVALID_MESSAGE"));
        } else if (!host && "CLOSED".equals(type)) {
            fail("DISCONNECTED");
        } else if (phase == Phase.LOBBY) {
            if (host && "BATTLE_READY".equals(type)) {
                cancelDeadline();
                phase = Phase.READY;
                listener.onReady(true);
            } else if (!host && "JOINED".equals(type)) {
                welcome(message);
            } else {
                invalid();
            }
        } else if (phase == Phase.READY && !host && "BATTLE_START".equals(type)) {
            phase = Phase.PLAYING;
            listener.onBattleStart();
        } else if (phase == Phase.PLAYING) {
            switch (type) {
                case "BATTLE_SCORE" -> updateOpponent(message, false);
                case "BATTLE_FINISH" -> updateOpponent(message, true);
                case "BATTLE_RESULT" -> {
                    // 只接受房主发出的、和双方已经锁定的成绩完全一致的结算。
                    if (!host && myDone && opponentDone
                            && Integer.valueOf(mine).equals(message.opt("guest"))
                            && Integer.valueOf(opponent).equals(message.opt("host"))) {
                        close();
                        listener.onResult(mine, opponent);
                    } else {
                        invalid();
                    }
                }
                default -> invalid();
            }
        } else {
            invalid();
        }
    }

    private void welcome(JSONObject message) {
        if (!Integer.valueOf(LanRoom.VERSION).equals(message.opt("version"))) {
            fail("VERSION_MISMATCH");
            return;
        }
        String name = message.optString("name").trim();
        if (!"PLAYER".equals(message.optString("role")) || name.isEmpty() || name.length() > 64
                || !"WAITING".equals(message.optString("status"))) {
            invalid();
            return;
        }
        Difficulty difficulty;
        try {
            difficulty = Difficulty.valueOf(message.optString("difficulty"));
        } catch (IllegalArgumentException badMode) {
            invalid();
            return;
        }
        cancelDeadline();
        phase = Phase.READY;
        peer.send("{\"type\":\"BATTLE_READY\"}");
        listener.onJoined(name, difficulty);
    }

    public void start() {
        if (host && phase == Phase.READY) {
            phase = Phase.PLAYING;
            peer.send("{\"type\":\"BATTLE_START\"}");
            listener.onBattleStart();
        }
    }

    /** 只发送变化后的累计分数，不传送生命值、画面或输入。 */
    public void score(int value) {
        if (phase == Phase.PLAYING && !myDone && value > mine) {
            mine = value;
            peer.send(scoreMessage("BATTLE_SCORE", value));
        }
    }

    public void finish(int value) {
        if (phase == Phase.PLAYING && !myDone && value >= mine) {
            mine = value;
            myDone = true;
            peer.send(scoreMessage("BATTLE_FINISH", value));
            settle();
        }
    }

    private static String scoreMessage(String type, int score) {
        return new JSONObject(Map.of("type", type, "score", score)).toString();
    }

    private void updateOpponent(JSONObject message, boolean done) {
        if (opponentDone || !(message.opt("score") instanceof Integer value) || value < opponent) {
            invalid();
            return;
        }
        opponent = value;
        opponentDone = done;
        listener.onOpponent(opponent, opponentDone);
        settle();
    }

    private void settle() {
        if (phase != Phase.PLAYING || !myDone || !opponentDone) {
            return;
        }
        if (host) {
            // finish 保证最后的分数和结果按序写完。随后关闭房间不会清空这个队列。
            peer.finish(new JSONObject(Map.of("type", "BATTLE_RESULT",
                    "host", mine, "guest", opponent)).toString());
            peer = null;
            close();
            listener.onResult(mine, opponent);
        } else {
            expectReply(peer);
        }
    }

    /** 握手和双方结束后的结算有超时，正常等待对手游戏结束不设时限。 */
    private void expectReply(LanConnection connection) {
        cancelDeadline();
        deadline = timer.schedule(() -> events.execute(() -> {
            if (peer == connection && (phase == Phase.LOBBY || (myDone && opponentDone))) {
                connection.close();
            }
        }), 10, TimeUnit.SECONDS);
    }

    private void cancelDeadline() {
        if (deadline != null) {
            deadline.cancel(false);
            deadline = null;
        }
    }

    private void invalid() {
        if (host && phase != Phase.PLAYING) {
            peer.close();
        } else {
            fail("INVALID_MESSAGE");
        }
    }

    private void fail(String code) {
        if (phase != Phase.CLOSED) {
            close();
            listener.onError(code);
        }
    }

    @Override public void close() {
        phase = Phase.CLOSED;
        cancelDeadline();
        timer.shutdownNow();
        if (peer != null) {
            peer.close();
            peer = null;
        }
    }
}
