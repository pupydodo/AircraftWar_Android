package edu.hitsz.network.lan;

import org.json.JSONException;
import org.json.JSONObject;

import java.net.InetAddress;
import java.util.Map;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

import edu.hitsz.application.BattleState;
import edu.hitsz.application.Difficulty;
import edu.hitsz.application.Game;

/**
 * 每端每局一个会话。连接线程只投递事件，所有状态变更、公开操作和界面回调
 * 在同一个串行执行器上处理（Android 使用主线程），无需跨线程访问游戏对象。
 */
public final class BattleSession implements LanRoom.BattleHandler, LanConnection.Listener, AutoCloseable {
    public static final int COUNTDOWN_SECONDS = 3;

    public interface Listener {
        void onJoined(String name, Difficulty difficulty);
        void onReady(boolean ready);
        void onBattleStart(int seconds);
        void onTimeChanged(int seconds);
        BattleState freezeGame();
        void onOpponent(BattleState state);
        void onResult(BattleState mine, BattleState opponent, boolean timedOut);
        void onError(String code);
    }

    private enum Phase { LOBBY, READY, PLAYING, STOPPING, CLOSED }

    private final LongSupplier nowMillis;
    private ScheduledFuture<?> clock;
    private long endsAt;
    private int remaining;
    private final boolean host;
    private final Executor events;
    private final Listener listener;
    private final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1);
    private ScheduledFuture<?> deadline;
    private int deadlineGeneration;
    private Phase phase = Phase.LOBBY;
    private LanConnection peer;
    private BattleState mine;
    private BattleState opponent;
    private ScheduledFuture<?> refresh;

    public BattleSession(boolean host, Executor events, Listener listener) {
        this(host, events, listener, () -> TimeUnit.NANOSECONDS.toMillis(System.nanoTime()));
    }

    BattleSession(boolean host, Executor events, Listener listener, LongSupplier nowMillis) {
        this.nowMillis = nowMillis;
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
            if (phase == Phase.PLAYING || phase == Phase.STOPPING) {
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
            if (message.opt("duration") instanceof Integer seconds && validDuration(seconds)) {
                begin(seconds);
            } else {
                invalid();
            }
        } else if (phase == Phase.PLAYING || phase == Phase.STOPPING) {
            receiveBattle(type, message);
        } else {
            invalid();
        }
    }

    /** TCP 保证同一方向消息有序。房主收到确认前，还要接收客机在途的最后几帧。 */
    private void receiveBattle(String type, JSONObject message) {
        boolean stopping = phase == Phase.STOPPING;
        if ("BATTLE_STATE".equals(type) && (host || !stopping)) {
            updateOpponent(message);
        } else if (!host && !stopping && "BATTLE_CLOCK".equals(type)
                && message.opt("remaining") instanceof Integer seconds
                && seconds > 0 && seconds < remaining) {
            remaining = seconds;
            listener.onTimeChanged(seconds);
            expectReply(peer);
        } else if (!host && !stopping && "BATTLE_STOP".equals(type)) {
            stopAtLimit();
        } else if (host && stopping && "BATTLE_STOPPED".equals(type) && opponent != null) {
            publishResult();
        } else if (!host && "BATTLE_RESULT".equals(type) && (stopping || bothDead())
                && opponent != null && Integer.valueOf(mine.score()).equals(message.opt("guest"))
                && Integer.valueOf(opponent.score()).equals(message.opt("host"))
                && endReason().equals(message.opt("reason"))) {
            close();
            listener.onResult(mine, opponent, stopping);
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

    private static boolean validDuration(int seconds) {
        return seconds == 60 || seconds == 120 || seconds == 180;
    }

    public void start(int seconds) {
        if (host && phase == Phase.READY && validDuration(seconds)) {
            peer.send(new JSONObject(Map.of("type", "BATTLE_START", "duration", seconds)).toString());
            begin(seconds);
        }
    }

    /** 预备倒数不计入比赛。仅房主安排计时任务，客机等待房主广播。 */
    private void begin(int seconds) {
        phase = Phase.PLAYING;
        remaining = seconds;
        if (host) {
            endsAt = nowMillis.getAsLong() + (COUNTDOWN_SECONDS + seconds) * 1000L;
            clock = timer.scheduleAtFixedRate(() -> events.execute(this::tickClock),
                    COUNTDOWN_SECONDS + 1, 1, TimeUnit.SECONDS);
        } else {
            expectReply(peer);
        }
        listener.onBattleStart(seconds);
    }

    /** 串行执行器上按单调时钟重新计算余秒，调度延迟时直接跳到正确的时间。 */
    void tickClock() {
        if (!host || phase != Phase.PLAYING) {
            return;
        }
        long left = endsAt - nowMillis.getAsLong();
        if (left <= 0) {
            stopAtLimit();
            return;
        }
        int seconds = (int) ((left + 999) / 1000);
        if (seconds < remaining) {
            remaining = seconds;
            peer.send(new JSONObject(Map.of("type", "BATTLE_CLOCK", "remaining", seconds)).toString());
            listener.onTimeChanged(seconds);
        }
    }

    /** 先阻止迟到的游戏回调，再取停机后的最终帧。已阵亡玩家的分数保持锁定。 */
    private void stopAtLimit() {
        phase = Phase.STOPPING;
        cancelClock();
        cancelRefresh();
        listener.onTimeChanged(0);
        BattleState lastFrame = listener.freezeGame();
        if (mine == null || (!mine.dead() && !mine.equals(lastFrame))) {
            if (mine != null && lastFrame.score() < mine.score()) {
                fail("INVALID_MESSAGE");
                return;
            }
            mine = lastFrame;
            sendState();
        }
        // 两端都先发送最终变化，再发停止信号或确认，房主收到确认才结算。
        peer.send(host ? "{\"type\":\"BATTLE_STOP\"}" : "{\"type\":\"BATTLE_STOPPED\"}");
        expectReply(peer);
    }

    private void cancelClock() {
        if (clock != null) {
            clock.cancel(false);
            clock = null;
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
            publishResult();
        } else {
            expectReply(peer);
        }
    }

    private String endReason() {
        return phase == Phase.STOPPING ? "TIME_UP" : "BOTH_DEAD";
    }

    /** 只有房主可以发布结果。finish 保证最终状态和结果按顺序写出。 */
    private void publishResult() {
        boolean timedOut = phase == Phase.STOPPING;
        peer.finish(new JSONObject(Map.of("type", "BATTLE_RESULT", "reason", endReason(),
                "host", mine.score(), "guest", opponent.score())).toString());
        peer = null;
        close();
        listener.onResult(mine, opponent, timedOut);
    }

    /** 握手、客机等待时钟、双方等待最终确认或结果时，均限制等待时间。 */
    private void expectReply(LanConnection connection) {
        cancelDeadline();
        int generation = deadlineGeneration;
        deadline = timer.schedule(() -> events.execute(() -> {
            if (peer == connection && generation == deadlineGeneration) {
                connection.close();
            }
        }), 10, TimeUnit.SECONDS);
    }

    private void cancelDeadline() {
        // 已投递到主线程的旧超时任务不能关闭刚收到新时钟的连接。
        deadlineGeneration++;
        if (deadline != null) {
            deadline.cancel(false);
            deadline = null;
        }
    }

    private void invalid() {
        if (host && (phase == Phase.LOBBY || phase == Phase.READY)) {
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
        cancelClock();
        timer.shutdownNow();
        if (peer != null) {
            peer.close();
            peer = null;
        }
    }
}
