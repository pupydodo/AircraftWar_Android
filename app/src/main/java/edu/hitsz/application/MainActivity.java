package edu.hitsz.application;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import edu.hitsz.aircraftwar.BuildConfig;
import edu.hitsz.aircraftwar.R;
import edu.hitsz.network.GameServer;
import okhttp3.Call;

public final class MainActivity extends AircraftWarActivity {
    private static final String MODE = "difficulty";
    private static final String AUDIO = "sound";

    private SharedPreferences preferences;
    private Difficulty difficulty;
    private boolean soundEnabled;
    private boolean scoresOpen;
    private Runnable unregisterBackCallback;
    private Call healthCheck;

    @Override
    protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        preferences = getSharedPreferences("settings", MODE_PRIVATE);
        difficulty = Difficulty.valueOf(preferences.getString(MODE, Difficulty.EASY.name()));
        soundEnabled = preferences.getBoolean(AUDIO, true);

        if (savedState != null && "SCORES".equals(savedState.getString("screen"))) {
            showScores();
        } else {
            showMenu();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("screen", scoresOpen ? "SCORES" : "MENU");
    }

    @Override
    protected void onDestroy() {
        cancelHealthCheck();
        clearScoreBackCallback();
        super.onDestroy();
    }

    @Override
    // API 30–32 use this method. BackApi33 handles gestures on newer devices.
    @SuppressLint("GestureBackNavigation")
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (scoresOpen) {
            showMenu();
        } else {
            super.onBackPressed();
        }
    }

    private void showMenu() {
        scoresOpen = false;
        clearScoreBackCallback();
        LinearLayout content = openPage();
        content.setGravity(Gravity.CENTER_VERTICAL);
        addHeading(content, R.string.app_name, 40);
        content.addView(text(getString(R.string.select_difficulty), 16, SECONDARY_TEXT, true),
                block(24));

        RadioGroup modes = new RadioGroup(this);
        modes.setOrientation(RadioGroup.VERTICAL);
        modes.setBackground(panelBackground());
        modes.setPadding(dp(12), dp(2), dp(12), dp(2));
        for (Difficulty mode : Difficulty.values()) {
            RadioButton choice = new RadioButton(this);
            choice.setId(View.generateViewId());
            choice.setText(mode.getDisplayName());
            choice.setTextSize(17);
            choice.setTextColor(FOREGROUND);
            choice.setMinHeight(dp(48));
            choice.setOnClickListener(view -> {
                difficulty = mode;
                preferences.edit().putString(MODE, mode.name()).apply();
            });
            modes.addView(choice, new RadioGroup.LayoutParams(MATCH, WRAP));
            if (mode == difficulty) {
                modes.check(choice.getId());
            }
        }
        content.addView(modes, block(10));

        Switch audio = new Switch(this);
        audio.setText(R.string.game_audio);
        audio.setTextSize(17);
        audio.setTextColor(FOREGROUND);
        audio.setMinHeight(dp(48));
        audio.setChecked(soundEnabled);
        audio.setOnCheckedChangeListener((button, checked) -> {
            soundEnabled = checked;
            preferences.edit().putBoolean(AUDIO, checked).apply();
        });
        content.addView(audio, block(10));

        content.addView(button(R.string.start_game, true, this::startGame), block(16));
        content.addView(button(R.string.battle_menu, false,
                () -> openLan(BattleActivity.newIntent(this, difficulty, soundEnabled))), block(6));
        LinearLayout rooms = new LinearLayout(this);
        rooms.addView(button(R.string.host_room, false,
                () -> openLan(GameActivity.hostIntent(this, difficulty, soundEnabled))),
                new LinearLayout.LayoutParams(0, WRAP, 1));
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, WRAP, 1);
        right.leftMargin = dp(8);
        rooms.addView(button(R.string.join_room, false,
                () -> openLan(new Intent(this, SpectateActivity.class))), right);
        content.addView(rooms, block(6));
        content.addView(button(R.string.leaderboard, false, this::showScores), block(6));

        if (BuildConfig.DEBUG) {
            Button checkButton = button(R.string.check_server, false);
            checkButton.setOnClickListener(view -> withServerPermission(
                    () -> checkServer(checkButton),
                    () -> checkButton.setText(R.string.server_permission_denied)));
            content.addView(checkButton, block(6));
        }
    }

    private void checkServer(Button check) {
        check.setEnabled(false);
        check.setText(R.string.checking_server);
        healthCheck = GameServer.checkHealth(healthy -> {
            healthCheck = null;
            check.setEnabled(true);
            check.setText(healthy ? R.string.server_ok : R.string.server_unavailable);
        });
    }

    private void cancelHealthCheck() {
        if (healthCheck != null) {
            healthCheck.cancel();
            healthCheck = null;
        }
    }

    /** 打开独立的游戏页，并传入菜单选中的难度和音效设置。 */
    private void startGame() {
        startActivity(GameActivity.newIntent(this, difficulty, soundEnabled));
    }

    private void openLan(Intent target) {
        withServerPermission(() -> startActivity(target),
                () -> Toast.makeText(this, R.string.server_permission_denied, Toast.LENGTH_LONG).show());
    }

    private void showScores() {
        cancelHealthCheck();
        scoresOpen = true;
        LinearLayout content = createPageContent();
        addHeading(content, R.string.leaderboard, 34);
        content.addView(button(R.string.main_menu, false, this::showMenu), block(12));
        addScoreList(content, difficulty, 20);
        if (Build.VERSION.SDK_INT >= 33 && unregisterBackCallback == null) {
            unregisterBackCallback = BackApi33.register(this, this::showMenu);
        }
    }

    private void clearScoreBackCallback() {
        if (unregisterBackCallback != null) {
            unregisterBackCallback.run();
            unregisterBackCallback = null;
        }
    }

    @TargetApi(33)
    @SuppressLint("UseRequiresApi")
    private static final class BackApi33 {
        static Runnable register(MainActivity owner, Runnable action) {
            OnBackInvokedDispatcher dispatcher = owner.getOnBackInvokedDispatcher();
            OnBackInvokedCallback callback = action::run;
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            return () -> dispatcher.unregisterOnBackInvokedCallback(callback);
        }
    }
}
