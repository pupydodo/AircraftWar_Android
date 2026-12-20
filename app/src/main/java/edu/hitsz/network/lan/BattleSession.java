package edu.hitsz.network.lan;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.InetAddress;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import edu.hitsz.application.BattleState;
import edu.hitsz.application.Difficulty;
import edu.hitsz.application.Game;

/**
 * 每端每局一个会话。连接线程只投递事件，所有状态变更、公开操作和界面回调
 * 在同一个串行执行器上处理（Android 使用主线程），无需跨线程访问游戏对象。
 */
public final class BattleSession implements LanRoom.BattleHandler, LanConnection.Listener, AutoCloseable {
    public interface Listener {
        void onJoined(String name, Difficulty difficulty);
        void onReady(boolean ready);
        void onBattleStart();
        void onOpponent(BattleState state);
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
    private BattleState mine;
    private BattleState opponent;
    private ScheduledFuture<?> refresh;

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
                case "BATTLE_STATE" -> updateOpponent(message);
                case "BATTLE_RESULT" -> {
                    // 只接受房主发出的、和双方已经锁定的成绩完全一致的结算。
                    if (!host && bothDead()
                            && Integer.valueOf(mine.score()).equals(message.opt("guest"))
                            && Integer.valueOf(opponent.score()).equals(message.opt("host"))) {
                        close();
                        listener.onResult(mine.score(), opponent.score());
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
        if (!Integer.valueOf(LanRoom.Role.PLAYER.version).equals(message.opt("version"))) {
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

    /** 主线程接收首帧和变化帧。阵亡帧包含最终得分，之后忽略迟到的游戏回调。 */
    public void update(BattleState state) {
        if (phase != Phase.PLAYING || (mine != null && (mine.dead() || state.score() < mine.score()))) {
            return;
        }
        if (state.equals(mine)) {
            return;
        }
        mine = state;
        sendState();
        if (mine.dead()) {
            cancelRefresh();
            settle();
        } else if (refresh == null) {
            // 定时线程只投递任务，在串行执行器中读取最新状态，避免旧帧覆盖新帧。
            refresh = timer.scheduleWithFixedDelay(() -> events.execute(() -> {
                if (phase == Phase.PLAYING && !mine.dead()) {
                    sendState();
                }
            }), 1, 1, TimeUnit.SECONDS);
        }
    }

    private void sendState() {
        peer.send(new JSONObject(Map.of("type", "BATTLE_STATE", "score", mine.score(),
                "hp", mine.hp(), "status", mine.dead() ? "DEAD" : "ALIVE")).toString());
    }

    private void cancelRefresh() {
        if (refresh != null) {
            refresh.cancel(false);
            refresh = null;
        }
    }

    /** 只允许分数持平或增加。回血合法，但阵亡是终态，不能复活或改分。 */
    private void updateOpponent(JSONObject message) {
        if (!(message.opt("score") instanceof Integer score) || score < 0
                || !(message.opt("hp") instanceof Integer hp) || hp < 0 || hp > Game.HERO_MAX_HP
                || !(hp == 0 ? "DEAD" : "ALIVE").equals(message.opt("status"))
                || (opponent != null && (opponent.dead() || score < opponent.score()))) {
            invalid();
            return;
        }
        BattleState state = new BattleState(score, hp);
        if (!state.equals(opponent)) {
            opponent = state;
            listener.onOpponent(state);
            settle();
        }
    }

    private boolean bothDead() {
        return mine != null && mine.dead() && opponent != null && opponent.dead();
    }

    private void settle() {
        if (phase != Phase.PLAYING || !bothDead()) {
            return;
        }
        if (host) {
            // finish 保证最后的分数和结果按序写完。随后关闭房间不会清空这个队列。
            peer.finish(new JSONObject(Map.of("type", "BATTLE_RESULT",
                    "host", mine.score(), "guest", opponent.score())).toString());
            peer = null;
            close();
            listener.onResult(mine.score(), opponent.score());
        } else {
            expectReply(peer);
        }
    }

    /** 握手和双方结束后的结算有超时，正常等待对手游戏结束不设时限。 */
    private void expectReply(LanConnection connection) {
        cancelDeadline();
        deadline = timer.schedule(() -> events.execute(() -> {
            if (peer == connection && (phase == Phase.LOBBY || bothDead())) {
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
        cancelRefresh();
        timer.shutdownNow();
        if (peer != null) {
            peer.close();
            peer = null;
        }
    }
}
