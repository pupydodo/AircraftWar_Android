package edu.hitsz.application;

import android.app.Activity;
import android.app.ActivityOptions;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.function.Supplier;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.network.GameServer;
import edu.hitsz.network.ServerAddress;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** 显式启用的实验五联调。在测试设备的两个显示屏上运行独立 Activity，使用实际 TCP 房间。 */
public class LabAcceptanceTest {
    private final Instrumentation app = InstrumentationRegistry.getInstrumentation();
    private final Context context = app.getTargetContext();
    private Activity host;
    private Activity guest;
    private ServerAddress original;

    @Before public void prepare() {
        assumeTrue("仅在专用测试设备运行", "yes".equals(argument("lab8")));
        original = GameServer.savedAddress(context);
        if (argument("testServer") != null) {
            GameServer.saveAddress(context, ServerAddress.parse(argument("testServer")));
        }
    }

    @After public void close() {
        app.runOnMainSync(() -> {
            if (guest != null) guest.finish();
            if (host != null) host.finish();
        });
        app.waitForIdleSync();
        if (original != null) GameServer.saveAddress(context, original);
    }

    private String argument(String key) {
        return InstrumentationRegistry.getArguments().getString(key);
    }

    private Activity launch(Intent intent, boolean secondScreen) {
        ActivityOptions options = ActivityOptions.makeBasic().setLaunchDisplayId(0);
        if (secondScreen) {
            // 使用 Android 开发者选项中的模拟辅助显示屏，保持两局同时在前台运行。
            var screens = context.getSystemService(DisplayManager.class).getDisplays();
            assertEquals("请在测试设备启用一个模拟辅助显示屏", 2, screens.length);
            options.setLaunchDisplayId(screens[1].getDisplayId());
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_MULTIPLE_TASK);
        return app.startActivitySync(intent, options.toBundle());
    }

    /** 查找和点击只在主线程执行，等待条件在测试线程轮询。 */
    private <T> T ui(Supplier<T> read) {
        AtomicReference<T> result = new AtomicReference<>();
        app.runOnMainSync(() -> result.set(read.get()));
        return result.get();
    }

    private void collect(View view, List<TextView> result) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof TextView text) result.add(text);
        if (view instanceof ViewGroup group) {
            for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), result);
        }
    }

    private List<TextView> labels(Activity page) {
        List<TextView> all = new ArrayList<>();
        collect(page.getWindow().getDecorView(), all);
        return all;
    }

    private List<String> texts(Activity page) {
        return ui(() -> {
            List<String> lines = new ArrayList<>();
            for (TextView label : labels(page)) lines.add(label.getText().toString());
            return lines;
        });
    }

    private List<String> waitFor(Activity page, int seconds, Predicate<List<String>> condition) {
        long deadline = SystemClock.elapsedRealtime() + seconds * 1000L;
        List<String> lines;
        do {
            lines = texts(page);
            if (condition.test(lines)) return lines;
            SystemClock.sleep(150);
        } while (SystemClock.elapsedRealtime() < deadline);
        throw new AssertionError("等待超时，当前页面 " + lines);
    }

    private void expect(Activity page, int label, int seconds) {
        waitFor(page, seconds, lines -> lines.contains(context.getString(label)));
    }

    private void click(Activity page, int label, Object... args) {
        String title = context.getString(label, args);
        waitFor(page, 10, lines -> lines.contains(title));
        app.runOnMainSync(() -> {
            for (TextView button : labels(page)) {
                if (title.contentEquals(button.getText()) && button.isEnabled() && button.isClickable()) {
                    // RadioButton 可由 RadioGroup 监听选中事件，此时 performClick 可能返回 false。
                    // 用下一页或榜单内容确认操作结果。
                    button.performClick();
                    return;
                }
            }
            fail("按钮不可用 " + title);
        });
    }

    private void enter(Activity page, String value) {
        app.runOnMainSync(() -> {
            for (TextView text : labels(page)) {
                if (text instanceof EditText field) {
                    field.setText(value);
                    return;
                }
            }
            fail("未找到输入框");
        });
    }

    private void joinRoom(boolean battle) {
        click(host, battle ? R.string.battle_create : R.string.room_open);
        String pattern = "[0-9.]+:[0-9]+";
        List<String> lobby = waitFor(host, 12, lines -> lines.stream().anyMatch(s -> s.matches(pattern)));
        String endpoint = lobby.stream().filter(s -> s.matches(pattern)).findFirst().orElseThrow();
        guest = launch(battle ? BattleActivity.newIntent(context, Difficulty.NORMAL, false)
                : new Intent(context, SpectateActivity.class), true);
        assertNotSame(host, guest);
        assertNotEquals(host.getWindow().getDecorView().getDisplay().getDisplayId(),
                guest.getWindow().getDecorView().getDisplay().getDisplayId());
        Log.i("Lab8", "页面显示屏 " + host.getWindow().getDecorView().getDisplay().getDisplayId()
                + " / " + guest.getWindow().getDecorView().getDisplay().getDisplayId());
        if (battle) click(guest, R.string.browser_join_battle);
        enter(guest, endpoint);
        click(guest, R.string.room_enter);
        expect(guest, battle ? R.string.battle_wait_start : R.string.spectate_waiting, 15);
        Log.i("Lab8", "已直连 " + endpoint);
    }

    private void startBattle(Difficulty mode, int seconds) {
        host = launch(BattleActivity.newIntent(context, mode, false), false);
        joinRoom(true);
        expect(host, R.string.battle_ready, 10);
        click(host, R.string.battle_seconds, seconds);
        click(host, R.string.battle_start);
        expect(host, R.string.battle_mine, 12);
        expect(guest, R.string.battle_mine, 12);
        Log.i("Lab8", "开局 " + texts(host) + " / " + texts(guest));
    }

    @Test public void leaveDuringPlayInterruptsMatch() {
        startBattle(Difficulty.EASY, 120);
        app.runOnMainSync(guest::finish);
        expect(host, R.string.battle_broken, 12);
        expect(host, R.string.battle_lost, 5);
        click(host, R.string.battle_again);
        expect(host, R.string.battle_create, 5);
    }

    @Test public void fullBattle() {
        startBattle(Difficulty.EASY, 60);
        // 随机生成的敌机不保证命中。记录比赛中段状态，胜负只在结算时核对。
        SystemClock.sleep(30000);
        Log.i("Lab8", "半程 " + texts(host) + " / " + texts(guest));
        expect(host, R.string.battle_time_up, 45);
        expect(guest, R.string.battle_time_up, 10);
        checkResults();
    }

    @Test public void bothDieBeforeLimit() {
        startBattle(Difficulty.HARD, 180);
        String waiting = context.getString(R.string.battle_locked);
        String ended = context.getString(R.string.battle_both_dead);
        waitFor(host, 185, lines -> lines.contains(waiting) || lines.contains(ended)
                || texts(guest).contains(waiting));
        Log.i("Lab8", "阵亡 " + texts(host) + " / " + texts(guest));
        expect(host, R.string.battle_both_dead, 185);
        expect(guest, R.string.battle_both_dead, 10);
        checkResults();
    }

    /** 从两块实际结算面板提取本机在前、对手在后的两组分数和 HP。 */
    private void checkResults() {
        List<String> first = texts(host);
        List<String> second = texts(guest);
        Log.i("Lab8", "结算 " + first + " / " + second);
        for (String pattern : new String[]{"[0-9]+", "HP .*"}) {
            List<String> left = new ArrayList<>();
            List<String> right = new ArrayList<>();
            for (String s : first) if (s.matches(pattern)) left.add(s);
            for (String s : second) if (s.matches(pattern)) right.add(s);
            assertEquals(2, left.size());
            assertEquals(List.of(left.get(1), left.get(0)), right);
            if (pattern.equals("[0-9]+")) {
                int gap = Integer.parseInt(left.get(0)) - Integer.parseInt(left.get(1));
                assertTrue(first.contains(outcome(gap)));
                assertTrue(second.contains(outcome(-gap)));
            }
        }
    }

    private String outcome(int gap) {
        return context.getString(gap == 0 ? R.string.battle_draw
                : gap > 0 ? R.string.battle_win : R.string.battle_lose);
    }

    @Test public void spectatorReceivesFinalScore() {
        host = launch(GameActivity.hostIntent(context, Difficulty.HARD, false), false);
        joinRoom(false);
        click(host, R.string.start_game);
        waitFor(guest, 12, lines -> !lines.contains(context.getString(R.string.spectate_waiting))
                && lines.contains(context.getString(R.string.spectate_exit)));
        expect(host, R.string.game_over, 170);
        expect(guest, R.string.spectate_again, 10);
        int score = resultScore();
        Log.i("Lab8", "房主得分 " + score + "，观战页 " + texts(guest));
        assertTrue(texts(guest).contains(context.getString(R.string.spectate_end, score)));
    }

    private int resultScore() {
        String result = texts(host).stream().filter(s -> s.contains("模式 · 得分"))
                .findFirst().orElseThrow();
        return Integer.parseInt(result.substring(result.lastIndexOf(' ') + 1));
    }

    /** 实机游戏自然结束后验证本地保存、上传和再玩一局。仅向显式指定的测试库写入。 */
    @Test public void playSaveUploadAndReplay() {
        assumeTrue(argument("testServer") != null && argument("player") != null);
        String name = argument("player");
        host = launch(GameActivity.newIntent(context, Difficulty.HARD, false), false);
        expect(host, R.string.game_over, 170);
        int score = resultScore();
        enter(host, name);
        click(host, R.string.save_score);
        expect(host, R.string.score_saved, 5);
        try (LeaderboardStore store = new LeaderboardStore(context)) {
            ScoreEntry saved = store.getScores(Difficulty.HARD).stream()
                    .filter(row -> row.player().equals(name) && row.score() == score)
                    .findFirst().orElseThrow();
            Log.i("Lab8", "本地保存 " + saved);
        }
        click(host, R.string.upload_score);
        expect(host, R.string.uploaded, 15);
        Log.i("Lab8", "上传完成，得分 " + score);
        click(host, R.string.replay);
        waitFor(host, 8, lines -> !lines.contains(context.getString(R.string.game_over)));
    }

    /** 在第二台测试实例从主菜单读取在线榜，不在本机插入任何记录。 */
    @Test public void readOtherDeviceScore() {
        assumeTrue(argument("testServer") != null && argument("player") != null);
        String name = argument("player");
        try (LeaderboardStore store = new LeaderboardStore(context)) {
            assertFalse(store.getScores(Difficulty.HARD).stream().anyMatch(row -> row.player().equals(name)));
        }
        host = launch(new Intent(context, MainActivity.class), false);
        app.runOnMainSync(() -> labels(host).stream()
                .filter(label -> Difficulty.HARD.getDisplayName().contentEquals(label.getText()))
                .findFirst().orElseThrow().performClick());
        click(host, R.string.leaderboard);
        click(host, R.string.online_scores);
        List<String> rows = waitFor(host, 15, lines -> lines.stream().anyMatch(s -> s.endsWith(name)));
        int row = 0;
        while (!rows.get(row).endsWith(name)) row++;
        String details = rows.get(row + 1);
        if (argument("score") != null) {
            assertTrue(details.startsWith(argument("score") + " 分 · "));
        }
        Log.i("Lab8", "另一实例回读 " + name + " 成功，" + details);
    }
}
