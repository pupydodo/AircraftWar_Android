package edu.hitsz.application;

import android.Manifest;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.Switch;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import edu.hitsz.aircraftwar.BuildConfig;
import edu.hitsz.aircraftwar.R;
import edu.hitsz.network.GameServer;
import okhttp3.Call;

public final class MainActivity extends AircraftWarActivity {
    private static final String MODE = "difficulty";
    private static final String AUDIO = "sound";
    private static final int REQUEST_LOCAL_NETWORK = 1;

    private SharedPreferences preferences;
    private Difficulty difficulty;
    private boolean soundEnabled;
    private boolean scoresOpen;
    private Runnable unregisterBackCallback;
    private Call healthCheck;
    private Button checkButton;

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
        content.addView(button(R.string.leaderboard, false, this::showScores), block(6));

        if (BuildConfig.DEBUG) {
            checkButton = button(R.string.check_server, false, this::requestServerCheck);
            content.addView(checkButton, block(6));
        }
    }

    private void requestServerCheck() {
        // Android 17 起，访问模拟器的宿主机地址需要本地网络权限。
        if (Build.VERSION.SDK_INT >= 37 && checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_LOCAL_NETWORK},
                    REQUEST_LOCAL_NETWORK);
            return;
        }
        checkServer(checkButton);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(requestCode, permissions, results);
        if (requestCode != REQUEST_LOCAL_NETWORK || checkButton == null || scoresOpen) {
            return;
        }
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) {
            checkServer(checkButton);
        } else {
            checkButton.setText(R.string.server_permission_denied);
        }
    }

    private void checkServer(Button check) {
        check.setEnabled(false);
        check.setText(R.string.checking_server);
        healthCheck = GameServer.checkHealth(healthy -> runOnUiThread(() -> {
            if (!check.isAttachedToWindow()) {
                return;
            }
            healthCheck = null;
            check.setEnabled(true);
            check.setText(healthy ? R.string.server_ok : R.string.server_unavailable);
        }));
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

    private void showScores() {
        cancelHealthCheck();
        checkButton = null;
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
