package edu.hitsz.application;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.database.SQLException;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;

import edu.hitsz.aircraftwar.R;

abstract class AircraftWarActivity extends Activity {
    static final int FOREGROUND = 0xFFF4FAFF;
    static final int SECONDARY_TEXT = 0xFFBBCBDD;
    static final int ACCENT = 0xFF80E7F5;
    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT;
    static final int WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;
    private static final int PANEL = 0xFF172C42;

    private FrameLayout root;
    private LeaderboardStore leaderboard;
    private LinearLayout scoreRows;
    private Difficulty scoreDifficulty;
    private AlertDialog deleteDialog;

    @Override
    @SuppressWarnings("deprecation")
    protected void onCreate(Bundle savedState) {
        super.onCreate(savedState);
        leaderboard = new LeaderboardStore(this);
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
    }

    @Override
    protected void onDestroy() {
        dismissDeleteDialog();
        leaderboard.close();
        super.onDestroy();
    }

    final void addScoreList(LinearLayout content, Difficulty difficulty, int topMargin) {
        TextView heading = text(getString(R.string.leaderboard_mode, difficulty.getDisplayName()),
                18, SECONDARY_TEXT, true);
        heading.setAccessibilityHeading(true);
        content.addView(heading, block(topMargin));
        scoreRows = new LinearLayout(this);
        scoreRows.setOrientation(LinearLayout.VERTICAL);
        scoreDifficulty = difficulty;
        content.addView(scoreRows, block(8));
        refreshScores();
    }

    final boolean addScore(Difficulty difficulty, String name, int score, long playedAt) {
        try {
            leaderboard.add(difficulty, name, score, playedAt);
            return true;
        } catch (SQLException error) {
            showScoreError();
            return false;
        }
    }

    final void refreshScores() {
        scoreRows.removeAllViews();
        List<LeaderboardStore.Entry> scores;
        try {
            scores = leaderboard.getScores(scoreDifficulty);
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
        Difficulty difficulty = scoreDifficulty;
        LinearLayout rows = scoreRows;
        AlertDialog confirmation = new AlertDialog.Builder(this)
                .setMessage(getString(R.string.delete_score_prompt, score.player, score.score))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, button) -> {
                    try {
                        leaderboard.delete(difficulty, score.id);
                        if (scoreRows == rows) {
                            refreshScores();
                        }
                    } catch (SQLException error) {
                        showScoreError();
                    }
                })
                .create();
        confirmation.setOnDismissListener(dialog -> {
            if (deleteDialog == dialog) {
                deleteDialog = null;
            }
        });
        deleteDialog = confirmation;
        confirmation.show();
    }

    private void dismissDeleteDialog() {
        if (deleteDialog != null) {
            deleteDialog.dismiss();
            deleteDialog = null;
        }
    }

    private void showScoreError() {
        Toast.makeText(this, R.string.leaderboard_error, Toast.LENGTH_SHORT).show();
    }

    final LinearLayout openPage() {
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

    final void present(View view) {
        dismissDeleteDialog();
        scoreRows = null;
        root.removeAllViews();
        root.addView(view, new FrameLayout.LayoutParams(MATCH, MATCH));
    }

    final void addHeading(LinearLayout content, int label, int size) {
        TextView heading = text(getString(label), size, FOREGROUND, true);
        heading.setAccessibilityHeading(true);
        content.addView(heading, block(0));
    }

    final TextView text(CharSequence value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) {
            view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        }
        return view;
    }

    final Button button(int label, boolean primary, Runnable action) {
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

    final GradientDrawable panelBackground() {
        GradientDrawable background = new GradientDrawable();
        background.setColor(PANEL);
        background.setCornerRadius(dp(12));
        return background;
    }

    final LinearLayout.LayoutParams block(int topMargin) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(MATCH, WRAP);
        params.topMargin = dp(topMargin);
        return params;
    }

    final int dp(int amount) {
        return Math.round(amount * getResources().getDisplayMetrics().density);
    }
}
