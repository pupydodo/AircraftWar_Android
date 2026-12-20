package edu.hitsz.network.lan;

import android.os.Handler;
import android.os.Looper;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;

import java.net.InetAddress;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import edu.hitsz.application.BattleState;
import edu.hitsz.application.Difficulty;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 使用设备自带的 JSON 实现，验证同一轮中双方几乎同时阵亡时的回调顺序与主线程交付。 */
public class LanBattleTest {
    private static final InetAddress LOCAL = InetAddress.getLoopbackAddress();

    @Test
    public void simultaneousFinishesReachBothMainThreadListenersBeforeDisconnect() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Side host = new Side(true);
        Side guest = new Side(false);
        try (LanRoom room = LanRoom.forBattle(List.of(LOCAL), "双人对战", Difficulty.NORMAL, host.session)) {
            instrumentation.runOnMainSync(() -> guest.session.connect(LOCAL, room.port(), null));
            guest.expect("JOIN 双人对战 NORMAL");
            host.expect("READY true");
            instrumentation.runOnMainSync(() -> host.session.start(120));
            host.expect("START");
            guest.expect("START");
            instrumentation.runOnMainSync(() -> {
                host.session.update(new BattleState(10, 270));
                guest.session.update(new BattleState(20, 270));
                host.session.update(new BattleState(30, 0));
                guest.session.update(new BattleState(40, 0));
            });
            host.expect("STATE 20 270");
            host.expect("STATE 40 0");
            host.expect("RESULT 30 40");
            guest.expect("STATE 10 270");
            guest.expect("STATE 30 0");
            guest.expect("RESULT 40 30");
        } finally {
            instrumentation.runOnMainSync(() -> {
                host.session.close();
                guest.session.close();
            });
        }
    }

    /** 按真实时间跑最短一局，覆盖调度器、Android 主线程及双方停机确认。 */
    @Test
    public void fullMinuteEndsOnBothSessionsWithTheLastScores() throws Exception {
        var instrumentation = InstrumentationRegistry.getInstrumentation();
        Side host = new Side(true);
        Side guest = new Side(false);
        try (LanRoom room = LanRoom.forBattle(List.of(LOCAL), "限时", Difficulty.EASY, host.session)) {
            instrumentation.runOnMainSync(() -> guest.session.connect(LOCAL, room.port(), null));
            guest.expect("JOIN 限时 EASY");
            host.expect("READY true");
            long started = System.nanoTime();
            instrumentation.runOnMainSync(() -> {
                host.finalFrame = new BattleState(10, 230);
                guest.finalFrame = new BattleState(30, 150);
                host.session.start(60);
            });
            host.expect("START");
            guest.expect("START");
            // 接受主线程繁忙时跳秒，但每条广播必须递减，且两端看到相同的时间。
            int last = 60;
            while (true) {
                String event = host.events.poll(8, TimeUnit.SECONDS);
                assertTrue("Expected clock, got " + event, event != null && event.startsWith("TIME "));
                int seconds = Integer.parseInt(event.substring(5));
                assertTrue(seconds >= 0 && seconds < last);
                if (seconds == 0) {
                    break;
                }
                guest.expect(event);
                last = seconds;
            }
            assertTrue(System.nanoTime() - started >= TimeUnit.SECONDS.toNanos(63));
            guest.expect("STATE 10 230");
            guest.expect("TIME 0");
            host.expect("STATE 30 150");
            host.expect("TIME_UP 10 30");
            guest.expect("TIME_UP 30 10");
        } finally {
            instrumentation.runOnMainSync(() -> {
                host.session.close();
                guest.session.close();
            });
        }
    }

    private static final class Side implements BattleSession.Listener {
        final BlockingQueue<String> events = new LinkedBlockingQueue<>();
        final BattleSession session;
        BattleState finalFrame;

        Side(boolean host) {
            Handler main = new Handler(Looper.getMainLooper());
            session = new BattleSession(host, main::post, this);
        }

        void expect(String expected) throws InterruptedException {
            assertEquals(expected, events.poll(6, TimeUnit.SECONDS));
        }

        void record(String event) {
            events.add(Looper.myLooper() == Looper.getMainLooper() ? event : "Wrong thread");
        }

        @Override public void onJoined(String name, Difficulty difficulty) {
            record("JOIN " + name + " " + difficulty.name());
        }
        @Override public void onReady(boolean ready) { record("READY " + ready); }
        @Override public void onBattleStart(int seconds) { record("START"); }
        @Override public void onTimeChanged(int seconds) { record("TIME " + seconds); }
        @Override public BattleState freezeGame() { return finalFrame; }
        @Override public void onOpponent(BattleState state) {
            record("STATE " + state.score() + " " + state.hp());
        }
        @Override public void onResult(BattleState mine, BattleState opponent, boolean timedOut) {
            record((timedOut ? "TIME_UP " : "RESULT ") + mine.score() + " " + opponent.score());
        }
        @Override public void onError(String code) { record("ERROR " + code); }
    }
}
