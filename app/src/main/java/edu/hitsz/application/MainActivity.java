package edu.hitsz.application;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.database.SQLException;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;

import edu.hitsz.aircraftwar.R;

public final class MainActivity extends Activity {
    private static final int FOREGROUND = 0xFFF4FAFF;
    private static final int SECONDARY_TEXT = 0xFFBBCBDD;
    private static final int ACCENT = 0xFF80E7F5;
    private static final int PANEL = 0xFF172C42;
    private static final String MODE = "difficulty";
    private static final String AUDIO = "sound";
    private static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    private static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    private enum Screen { MENU, PLAYING, RESULT, SCORES }

    private FrameLayout root;
    private SharedPreferences preferences;
    private LeaderboardStore leaderboard;
    private Screen screen;
    private Difficulty difficulty;
    private boolean soundEnabled;
    private boolean resumed;
    private BaseGame gameView;
    private int gameId;
    private Runnable unregisterBackCallback;

    private int resultScore;
    private long resultTime;
    private boolean scoreSaved;
    private EditText nameInput;
    private Button saveScoreButton;
    private LinearLayout scoreRows;

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        preferences = getSharedPreferences("settings", MODE_PRIVATE);
        leaderboard = new LeaderboardStore(this);
        difficulty = Difficulty.valueOf(preferences.getString(MODE, Difficulty.EASY.name()));
        soundEnabled = preferences.getBoolean(AUDIO, true);

        if (Build.VERSION.SDK_INT < 35) {
            getWindow().setDecorFitsSystemWindows(false);
        }
        root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF0A1423, 0xFF152E47}));
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            Insets bars = insets.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            int keyboard = insets.getInsets(WindowInsets.Type.ime()).bottom;
            view.setPadding(bars.left, bars.top, bars.right, Math.max(bars.bottom, keyboard));
            return WindowInsets.CONSUMED;
        });
        setContentView(root);

        Screen previous = savedState == null
                ? Screen.MENU : Screen.valueOf(savedState.getString("screen", Screen.MENU.name()));
        switch (previous) {
            case PLAYING:
                startGame();
                break;
            case RESULT:
                resultScore = savedState.getInt("score");
                resultTime = savedState.getLong("time");
                scoreSaved = savedState.getBoolean("saved");
                showResult(savedState.getString("name", ""));
                break;
            case SCORES:
                showScores();
                break;
            case MENU:
                showMenu();
                break;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("screen", screen.name());
        if (screen == Screen.RESULT) {
            state.putInt("score", resultScore);
            state.putLong("time", resultTime);
            state.putBoolean("saved", scoreSaved);
            state.putString("name", nameInput.getText().toString());
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = true;
        if (gameView != null) {
            gameView.resume();
        }
    }

    @Override
    protected void onPause() {
        resumed = false;
        if (gameView != null) {
            gameView.pause();
        }
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (unregisterBackCallback != null) {
            unregisterBackCallback.run();
        }
        stopGame();
        leaderboard.close();
        super.onDestroy();
    }

    @Override
    // API 30–32 use this method. BackApi33 handles gestures on newer devices.
    @SuppressLint("GestureBackNavigation")
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (screen == Screen.MENU) {
            super.onBackPressed();
        } else {
            showMenu();
        }
    }

    private void showMenu() {
        screen = Screen.MENU;
        stopGame();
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
    }

    private void startGame() {
        stopGame();
        screen = Screen.PLAYING;
        int id = ++gameId;
        gameView = new BaseGame(this, difficulty, soundEnabled, score -> {
            if (gameId == id && screen == Screen.PLAYING) {
                resultScore = score;
                resultTime = System.currentTimeMillis();
                scoreSaved = false;
                showResult("");
            }
        });
        present(gameView);
        if (resumed) {
            gameView.resume();
        }
    }

    private void stopGame() {
        if (gameView != null) {
            gameId++;
            gameView.release();
            gameView = null;
        }
    }

    private void showResult(String player) {
        screen = Screen.RESULT;
        LinearLayout content = openPage();
        addHeading(content, R.string.game_over, 34);
        content.addView(text(getString(R.string.result_score, difficulty.getDisplayName(), resultScore),
                24, ACCENT, true), block(8));

        nameInput = new EditText(this);
        nameInput.setHint(R.string.player_name);
        nameInput.setSingleLine(true);
        nameInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        nameInput.setText(player);
        nameInput.setMinHeight(dp(48));
        content.addView(nameInput, block(16));
        saveScoreButton = button(R.string.save_score, false, this::saveScore);
        if (scoreSaved) {
            markScoreSaved();
        }
        content.addView(saveScoreButton, block(6));
        content.addView(button(R.string.replay, true, this::startGame), block(14));
        content.addView(button(R.string.main_menu, false, this::showMenu), block(6));
        addScoreList(content, 24);
    }

    private void showScores() {
        screen = Screen.SCORES;
        LinearLayout content = openPage();
        addHeading(content, R.string.leaderboard, 34);
        content.addView(button(R.string.main_menu, false, this::showMenu), block(12));
        addScoreList(content, 20);
    }

    private void addScoreList(LinearLayout content, int topMargin) {
        TextView heading = text(getString(R.string.leaderboard_mode, difficulty.getDisplayName()),
                18, SECONDARY_TEXT, true);
        heading.setAccessibilityHeading(true);
        content.addView(heading, block(topMargin));
        scoreRows = new LinearLayout(this);
        scoreRows.setOrientation(LinearLayout.VERTICAL);
        content.addView(scoreRows, block(8));
        refreshScores();
    }

    private void saveScore() {
        String name = nameInput.getText().toString().trim();
        if (name.isEmpty()) {
            nameInput.requestFocus();
            nameInput.setError(getString(R.string.player_name_required));
            return;
        }
        try {
            leaderboard.add(difficulty, name, resultScore, resultTime);
        } catch (SQLException error) {
            showScoreError();
            return;
        }
        markScoreSaved();
        WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) {
            controller.hide(WindowInsets.Type.ime());
        }
        refreshScores();
    }

    private void markScoreSaved() {
        scoreSaved = true;
        nameInput.setEnabled(false);
        saveScoreButton.setText(R.string.score_saved);
        saveScoreButton.setEnabled(false);
    }

    private void refreshScores() {
        scoreRows.removeAllViews();
        List<LeaderboardStore.Entry> scores;
        try {
            scores = leaderboard.getScores(difficulty);
        } catch (SQLException error) {
            scoreRows.addView(text(getString(R.string.leaderboard_error), 16, SECONDARY_TEXT, false));
            return;
        }
        if (scores.isEmpty()) {
            scoreRows.addView(text(getString(R.string.no_scores), 16, SECONDARY_TEXT, false));
            return;
        }
        DateFormat dates = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
        for (int index = 0; index < scores.size(); index++) {
            addScoreRow(index + 1, scores.get(index), dates);
        }
    }

    private void addScoreRow(int rank, LeaderboardStore.Entry score, DateFormat dates) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(4), dp(8), dp(4));
        row.setBackground(panelBackground());

        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        details.addView(text(getString(R.string.score_row, rank, score.player), 16, FOREGROUND, true));
        details.addView(text(getString(R.string.score_row_detail, score.score,
                dates.format(new Date(score.playedAt))), 14, SECONDARY_TEXT, false));
        row.addView(details, new LinearLayout.LayoutParams(0, WRAP, 1));

        Button delete = button(R.string.delete, false, () -> confirmDelete(score));
        delete.setContentDescription(getString(R.string.delete_score_for, score.player));
        row.addView(delete, new LinearLayout.LayoutParams(WRAP, WRAP));
        scoreRows.addView(row, block(6));
    }

    private void confirmDelete(LeaderboardStore.Entry score) {
        new AlertDialog.Builder(this)
                .setMessage(getString(R.string.delete_score_prompt, score.player, score.score))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, button) -> {
                    try {
                        leaderboard.delete(difficulty, score.id);
                        refreshScores();
                    } catch (SQLException error) {
                        showScoreError();
                    }
                })
                .show();
    }

    private void showScoreError() {
        Toast.makeText(this, R.string.leaderboard_error, Toast.LENGTH_SHORT).show();
    }

    private LinearLayout openPage() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(24), dp(24), dp(24));
        content.setFocusableInTouchMode(true);
        scroll.addView(content, new ScrollView.LayoutParams(MATCH, WRAP));
        present(scroll);
        content.requestFocus();
        return content;
    }

    private void present(View view) {
        root.removeAllViews();
        root.addView(view, new FrameLayout.LayoutParams(MATCH, MATCH));
        if (Build.VERSION.SDK_INT >= 33) {
            if (screen == Screen.MENU && unregisterBackCallback != null) {
                unregisterBackCallback.run();
                unregisterBackCallback = null;
            } else if (screen != Screen.MENU && unregisterBackCallback == null) {
                unregisterBackCallback = BackApi33.register(this, this::showMenu);
            }
        }
    }

    private void addHeading(LinearLayout content, int label, int size) {
        TextView heading = text(getString(label), size, FOREGROUND, true);
        heading.setAccessibilityHeading(true);
        content.addView(heading, block(0));
    }

    private TextView text(CharSequence value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        return view;
    }

    private Button button(int label, boolean primary, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(16);
        button.setMinHeight(dp(52));
        button.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_enabled}, {}},
                new int[]{primary ? Color.rgb(10, 31, 42) : FOREGROUND, SECONDARY_TEXT}));
        button.setBackgroundTintList(new ColorStateList(new int[][]{{android.R.attr.state_enabled}, {}},
                new int[]{primary ? ACCENT : PANEL, 0xFF142437}));
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private GradientDrawable panelBackground() {
        GradientDrawable background = new GradientDrawable();
        background.setColor(PANEL);
        background.setCornerRadius(dp(12));
        return background;
    }

    private LinearLayout.LayoutParams block(int topMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.topMargin = dp(topMargin);
        return params;
    }

    private int dp(int amount) {
        return Math.round(amount * getResources().getDisplayMetrics().density);
    }

    @android.annotation.TargetApi(33)
    @SuppressLint("UseRequiresApi")
    private static final class BackApi33 {
        static Runnable register(Activity owner, Runnable action) {
            OnBackInvokedDispatcher dispatcher = owner.getOnBackInvokedDispatcher();
            OnBackInvokedCallback callback = action::run;
            dispatcher.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            return () -> dispatcher.unregisterOnBackInvokedCallback(callback);
        }
    }
}
