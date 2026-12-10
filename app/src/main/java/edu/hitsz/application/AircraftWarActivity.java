package edu.hitsz.application;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.res.ColorStateList;
import android.database.SQLException;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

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
    private LeaderboardAdapter scoreAdapter;
    private TextView scoreStatus;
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

    /** 将页面内容作为榜单表头，供主菜单和结算页共用。 */
    final void addScoreList(LinearLayout content, Difficulty difficulty, int topMargin) {
        TextView heading = text(getString(R.string.leaderboard_mode, difficulty.getDisplayName()),
                18, SECONDARY_TEXT, true);
        heading.setAccessibilityHeading(true);
        content.addView(heading, block(topMargin));
        TextView status = text("", 16, SECONDARY_TEXT, false);
        content.addView(status, block(8));

        ListView list = new ListView(this);
        list.setPadding(dp(24), 0, dp(24), dp(18));
        list.setDivider(new ColorDrawable(Color.TRANSPARENT));
        list.setDividerHeight(dp(6));


        list.setItemsCanFocus(true);
        // 让页面控件和成绩共用一次滚动，避免嵌套两个滚动容器。
        list.addHeaderView(content, null, false);
        LeaderboardAdapter adapter = new LeaderboardAdapter(this,
                score -> confirmDelete(difficulty, score));
        list.setAdapter(adapter);
        present(list);
        content.requestFocus();

        scoreAdapter = adapter;
        scoreStatus = status;
        scoreDifficulty = difficulty;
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

    /** 保存或删除后重新查询 SQLite，让排名和空列表提示跟随查询结果。 */
    final void refreshScores() {
        List<LeaderboardStore.Entry> scores;
        try {
            scores = leaderboard.getScores(scoreDifficulty);
        } catch (SQLException error) {
            scoreAdapter.replaceScores(List.of());
            scoreStatus.setText(R.string.leaderboard_error);
            scoreStatus.setVisibility(View.VISIBLE);
            return;
        }
        scoreAdapter.replaceScores(scores);
        scoreStatus.setText(R.string.no_scores);
        scoreStatus.setVisibility(scores.isEmpty() ? View.VISIBLE : View.GONE);
    }

    private void confirmDelete(Difficulty difficulty, LeaderboardStore.Entry score) {
        LeaderboardAdapter adapter = scoreAdapter;
        AlertDialog confirmation = new AlertDialog.Builder(this)
                .setMessage(getString(R.string.delete_score_prompt, score.player, score.score))
                .setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.delete, (dialog, button) -> {
                    try {
                        leaderboard.delete(difficulty, score.id);
                        // 页面可能已切换，只刷新发起删除的榜单。
                        if (scoreAdapter == adapter) {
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
        LinearLayout content = createPageContent();
        content.setPadding(dp(24), dp(24), dp(24), dp(24));
        scroll.addView(content, new ScrollView.LayoutParams(MATCH, WRAP));
        present(scroll);
        content.requestFocus();
        return content;
    }

    final LinearLayout createPageContent() {
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);

        content.setPadding(0, dp(24), 0, dp(6));
        content.setFocusableInTouchMode(true);
        return content;
    }
    final void present(View view) {
        dismissDeleteDialog();
        scoreAdapter = null;
        scoreStatus = null;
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
        Button button = button(label, primary);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    final Button button(int label, boolean primary) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(16);
        button.setMinHeight(dp(52));
        button.setTextColor(new ColorStateList(new int[][]{{android.R.attr.state_enabled}, {}},
                new int[]{primary ? Color.rgb(10, 31, 42) : FOREGROUND, SECONDARY_TEXT}));
        button.setBackgroundTintList(new ColorStateList(new int[][]{{android.R.attr.state_enabled}, {}},
                new int[]{primary ? ACCENT : PANEL, 0xFF142437}));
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
