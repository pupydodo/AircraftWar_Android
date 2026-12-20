package edu.hitsz.application;

import android.content.Context;
import android.content.Intent;
import android.net.Network;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.net.InetAddress;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.network.lan.BattleSession;
import edu.hitsz.network.lan.LanDiscovery;

/** 两台设备各跑一局 BaseGame，只交换玩家状态和对战控制消息。 */
public final class BattleActivity extends AircraftWarActivity implements BattleSession.Listener {
    private static final int RIVAL = 0xFFFFC58C;
    private static final int COUNTDOWN_MS = BattleSession.COUNTDOWN_SECONDS * 1000;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable countdown = this::tickCountdown;
    private long startAt;
    private TextView count;
    private Difficulty difficulty;
    private boolean sound;
    private boolean guest;
    private boolean resumed;
    private boolean playing;
    private HostRoom host;
    private RoomBrowser browser;
    private BattleSession session;
    private BaseGame game;
    private BattleState mine = BattleState.INITIAL;
    private BattleState opponent = BattleState.INITIAL;
    private TextView myScore;
    private TextView otherScore;
    private TextView myHealth;
    private TextView otherHealth;
    private TextView difference;
    private boolean settled;
    private boolean timedOut;
    private int remaining;
    private TextView clockLabel;

    static Intent newIntent(Context context, Difficulty difficulty, boolean sound) {
        return new Intent(context, BattleActivity.class)
                .putExtra("difficulty", difficulty.name()).putExtra("sound", sound);
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        sound = getIntent().getBooleanExtra("sound", true);
        String mode = getIntent().getStringExtra("difficulty");
        difficulty = mode == null ? Difficulty.EASY : Difficulty.valueOf(mode);
        if (state != null && state.getBoolean("settled")) {
            guest = state.getBoolean("guest");
            difficulty = Difficulty.valueOf(state.getString("difficulty", difficulty.name()));
            onResult(new BattleState(state.getInt("mine"), state.getInt("myHp")),
                    new BattleState(state.getInt("opponent"), state.getInt("otherHp")),
                    state.getBoolean("timedOut"));
        } else if (state != null && state.getBoolean("guest")) {
            showBrowser(state.getString("address", ""));
        } else {
            showHost();
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("guest", guest);
        if (browser != null) {
            state.putString("address", browser.address());
        }
        if (settled) {
            state.putBoolean("settled", true);
            state.putBoolean("timedOut", timedOut);
            state.putInt("myHp", mine.hp());
            state.putInt("otherHp", opponent.hp());
            state.putString("difficulty", difficulty.name());
            state.putInt("mine", mine.score());
            state.putInt("opponent", opponent.score());
        }
    }

    private void showHost() {
        reset();
        guest = false;
        session = new BattleSession(true, main::post, this);
        host = new HostRoom(this, difficulty, () -> session.start(host.durationSeconds()));
        host.open(session, () -> showBrowser(""));
    }

    private void showBrowser(String address) {
        reset();
        guest = true;
        browser = new RoomBrowser(this, LanDiscovery.Mode.BATTLE, this::connect);
        browser.show(address);
        if (resumed) {
            browser.start();
        }
    }

    private void connect(InetAddress address, int port, Network route) {
        session = new BattleSession(false, main::post, this);
        session.connect(address, port, route == null ? null : route::bindSocket);
    }

    @Override public void onJoined(String name, Difficulty difficulty) {
        browser.stop();
        browser = null;
        // 客机仅本局跟随房主难度，不修改自己的单机偏好或声音开关。
        this.difficulty = difficulty;
        LinearLayout page = page();
        page.addView(line(getString(R.string.battle_title, difficulty.getDisplayName()),
                22, SECONDARY_TEXT), block(0));
        page.addView(line(name, 30, ACCENT), block(14));
        page.addView(line(getString(R.string.battle_wait_start), 18, FOREGROUND), block(20));
        page.addView(line(getString(R.string.battle_rules), 16, SECONDARY_TEXT), block(12));
        page.addView(button(R.string.battle_leave, false, this::finish), block(24));
    }

    @Override public void onReady(boolean ready) {
        host.setReady(ready);
    }

    @Override public void onBattleStart(int seconds) {
        remaining = seconds;
        if (host != null) {
            host.stopAdvertising();
        }
        startAt = SystemClock.uptimeMillis() + COUNTDOWN_MS;
        LinearLayout page = page();
        page.addView(line(getString(R.string.battle_countdown, seconds), 24, FOREGROUND), block(0));
        count = line("", 72, ACCENT);
        page.addView(count, block(10));
        page.addView(line(getString(R.string.battle_rules), 16, SECONDARY_TEXT), block(16));
        game = new BaseGame(this, difficulty, sound, (score, duration) -> finished(score));
        game.setBattleListener(state -> {
            mine = state;
            updateScores();
            session.update(state);
        });
        game.setKeepScreenOn(true);
        tickCountdown();
    }

    private void tickCountdown() {
        long remaining = startAt - SystemClock.uptimeMillis();
        if (remaining > 0) {
            long seconds = (remaining + 999) / 1000;
            count.setText(getString(R.string.battle_number, seconds));
            main.postDelayed(countdown, remaining - (seconds - 1) * 1000);
            return;
        }
        count = null;
        LinearLayout field = new LinearLayout(this);
        field.setOrientation(LinearLayout.VERTICAL);
        field.addView(scoreboard(), block(0));
        field.addView(game, new LinearLayout.LayoutParams(MATCH, 0, 1));
        present(field);
        playing = true;
        if (resumed) {
            game.resume();
        }
    }

    @Override public void onOpponent(BattleState state) {
        opponent = state;
        updateScores();
    }

    /** 对局和阵亡等待页共用房主广播的剩余时间，退到后台也不暂停比赛计时。 */
    @Override public void onTimeChanged(int seconds) {
        remaining = seconds;
        if (clockLabel != null) {
            clockLabel.setText(getString(R.string.battle_clock, seconds / 60, seconds % 60));
        }
    }

    @Override public BattleState freezeGame() {
        main.removeCallbacks(countdown);
        playing = false;
        mine = game.freezeBattle();
        game = null;
        LinearLayout page = page();
        page.addView(line(getString(R.string.battle_settling), 22, FOREGROUND), block(0));
        page.addView(scoreboard(), block(20));
        return mine;
    }

    private void finished(int score) {
        playing = false;
        mine = new BattleState(score, 0);
        LinearLayout page = page();
        page.addView(line(getString(opponent.dead() ? R.string.battle_settling : R.string.battle_wait_score),
                25, FOREGROUND), block(0));
        page.addView(scoreboard(), block(24));
        if (!opponent.dead()) {
            page.addView(line(getString(R.string.battle_locked), 16, SECONDARY_TEXT), block(16));
        }
        page.addView(button(R.string.battle_leave, false, this::finish), block(20));
        // 房主若最后阵亡，update 会同步回调 onResult，必须让结算页成为最后呈现的页面。
        session.update(mine);
    }

    @Override public void onResult(BattleState mine, BattleState opponent, boolean timedOut) {
        disconnect();
        settled = true;
        this.mine = mine;
        this.opponent = opponent;
        this.timedOut = timedOut;
        LinearLayout page = page();
        int outcome = mine.score() == opponent.score() ? R.string.battle_draw
                : mine.score() > opponent.score() ? R.string.battle_win : R.string.battle_lose;
        page.addView(line(getString(R.string.battle_result, difficulty.getDisplayName()),
                18, SECONDARY_TEXT), block(0));
        page.addView(line(getString(outcome), 36, mine.score() >= opponent.score() ? ACCENT : RIVAL), block(12));
        page.addView(line(getString(timedOut ? R.string.battle_time_up : R.string.battle_both_dead),
                16, SECONDARY_TEXT), block(10));
        page.addView(scoreboard(), block(22));
        addActions(page);
    }

    @Override public void onError(String code) {
        if (browser != null) {
            session = null;
            browser.showError(switch (code) {
                case "SPECTATE_ONLY" -> R.string.battle_spectate_only;
                case "PLAYER_SLOT_TAKEN" -> R.string.battle_full;
                case "VERSION_MISMATCH" -> R.string.room_wrong_version;
                default -> R.string.room_join_failed;
            });
            return;
        }
        reset();
        LinearLayout page = page();
        page.addView(line(getString(R.string.battle_broken), 30, FOREGROUND), block(0));
        int reason = "INVALID_MESSAGE".equals(code) ? R.string.battle_bad_score : R.string.battle_lost;
        page.addView(line(getString(reason), 17, SECONDARY_TEXT), block(14));
        addActions(page);
    }

    private void addActions(LinearLayout page) {
        if (guest) {
            page.addView(button(R.string.battle_find_another, true, () -> showBrowser("")), block(24));
        } else {
            page.addView(button(R.string.battle_again, true, this::showHost), block(24));
        }
        page.addView(button(R.string.main_menu, false, this::finish), block(6));
    }

    private LinearLayout page() {
        LinearLayout content = openPage();
        content.setGravity(Gravity.CENTER_VERTICAL);
        return content;
    }

    private TextView line(String value, int size, int color) {
        TextView text = text(value, size, color, color != SECONDARY_TEXT);
        text.setGravity(Gravity.CENTER);
        return text;
    }

    private LinearLayout scoreboard() {
        LinearLayout bar = new LinearLayout(this);
        bar.setBackground(panelBackground());
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(4), dp(6), dp(4), dp(6));
        myScore = line("", 24, ACCENT);
        otherScore = line("", 24, RIVAL);
        myHealth = line("", 13, ACCENT);
        otherHealth = line("", 13, RIVAL);
        difference = line("", 15, FOREGROUND);
        bar.addView(column(line(getString(R.string.battle_mine), 14, SECONDARY_TEXT), myScore, myHealth),
                new LinearLayout.LayoutParams(0, WRAP, 1));
        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        if (!settled) {
            clockLabel = line("", 20, FOREGROUND);
            center.addView(clockLabel, block(0));
            onTimeChanged(remaining);
        }
        center.addView(difference, block(0));
        bar.addView(center, new LinearLayout.LayoutParams(0, WRAP, 1));
        bar.addView(column(line(getString(R.string.battle_other), 14, SECONDARY_TEXT), otherScore, otherHealth), new LinearLayout.LayoutParams(0, WRAP, 1));
        updateScores();
        return bar;
    }

    private LinearLayout column(TextView label, TextView score, TextView health) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.addView(label, block(0));
        column.addView(score, block(0));
        column.addView(health, block(0));
        return column;
    }

    private void updateScores() {
        if (myScore == null) {
            return;
        }
        myScore.setText(getString(R.string.battle_number, mine.score()));
        otherScore.setText(getString(R.string.battle_number, opponent.score()));
        myHealth.setText(healthText(mine));
        otherHealth.setText(healthText(opponent));
        int gap = mine.score() - opponent.score();
        difference.setText(gap == 0 ? getString(R.string.battle_even)
                : getString(gap > 0 ? R.string.battle_ahead : R.string.battle_behind, Math.abs(gap)));
    }

    private String healthText(BattleState state) {
        return getString(state.dead() ? R.string.battle_dead : R.string.battle_alive, state.hp());
    }

    @Override protected void onStart() {
        super.onStart();
        if (browser != null) {
            browser.start();
        }
    }

    @Override protected void onResume() {
        super.onResume();
        resumed = true;
        if (playing) {
            game.resume();
        }
    }

    @Override protected void onPause() {
        resumed = false;
        if (game != null) {
            game.pause();
        }
        super.onPause();
    }

    @Override protected void onStop() {
        if (browser != null) {
            browser.stop();
            if (session != null) {
                session.close();
                session = null;
            }
        }
        super.onStop();
    }

    @Override protected void onDestroy() {
        reset();
        super.onDestroy();
    }

    private void disconnect() {
        main.removeCallbacks(countdown);
        count = null;
        if (session != null) {
            session.close();
            session = null;
        }
        if (host != null) {
            host.close();
            host = null;
        }
        if (browser != null) {
            browser.stop();
            browser = null;
        }
    }

    private void reset() {
        disconnect();
        if (game != null) {
            game.release();
            game = null;
        }
        mine = opponent = BattleState.INITIAL;
        playing = settled = timedOut = false;
        clockLabel = null;
        myScore = otherScore = myHealth = otherHealth = difference = null;
    }
}
