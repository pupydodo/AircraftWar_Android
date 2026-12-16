package edu.hitsz.application;

import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;

import edu.hitsz.aircraftwar.R;

import static edu.hitsz.application.AircraftWarActivity.ACCENT;
import static edu.hitsz.application.AircraftWarActivity.FOREGROUND;
import static edu.hitsz.application.AircraftWarActivity.SECONDARY_TEXT;
import static edu.hitsz.application.AircraftWarActivity.WRAP;

/** 将已排好序的成绩绑定到可复用的榜单行，点击删除时把该条成绩交回页面。 */
final class LeaderboardAdapter extends BaseAdapter {
    private final AircraftWarActivity activity;
    private final Consumer<ScoreEntry> onDelete;
    private final DateFormat dates = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT);
    private List<ScoreEntry> scores = List.of();

    LeaderboardAdapter(AircraftWarActivity activity, Consumer<ScoreEntry> onDelete) {
        this.activity = activity;
        this.onDelete = onDelete;
    }

    void replaceScores(List<ScoreEntry> scores) {
        this.scores = scores;
        // 通知 ListView 重新读取条目数量并绑定可见行。
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return scores.size();
    }

    @Override
    public ScoreEntry getItem(int position) {
        return scores.get(position);
    }

    @Override
    public long getItemId(int position) {
        // 两个数据库可能生成相同的正整数 ID，在线榜用负数区分。
        ScoreEntry entry = getItem(position);
        return entry.isOnline() ? -entry.id() : entry.id();
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ScoreRow row = convertView == null ? new ScoreRow(activity) : (ScoreRow) convertView;
        ScoreEntry score = getItem(position);
        row.title.setText(activity.getString(R.string.score_row, position + 1, score.player()));
        row.title.setTextColor(position == 0 ? ACCENT : FOREGROUND);
        String date = dates.format(new Date(score.timestamp()));
        // ListView 会复用本地和在线榜单行，切换时必须重置删除按钮。
        if (score.isOnline()) {
            row.details.setText(activity.getString(R.string.online_row_detail,
                    score.score(), score.duration(), date));
            row.delete.setVisibility(View.GONE);
            row.delete.setOnClickListener(null);
        } else {
            row.details.setText(activity.getString(R.string.score_row_detail, score.score(), date));
            row.delete.setVisibility(View.VISIBLE);
            row.delete.setContentDescription(activity.getString(R.string.delete_score_for, score.player()));
            row.delete.setOnClickListener(view -> onDelete.accept(score));
        }
        return row;
    }

    private static final class ScoreRow extends LinearLayout {
        final TextView title;
        final TextView details;
        final Button delete;

        ScoreRow(AircraftWarActivity activity) {
            super(activity);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(activity.dp(12), activity.dp(4), activity.dp(8), activity.dp(4));
            setBackground(activity.panelBackground());

            LinearLayout scoreText = new LinearLayout(activity);
            scoreText.setOrientation(VERTICAL);
            title = activity.text("", 16, FOREGROUND, true);
            details = activity.text("", 14, SECONDARY_TEXT, false);
            scoreText.addView(title);
            scoreText.addView(details);
            addView(scoreText, new LayoutParams(0, WRAP, 1));

            delete = activity.button(R.string.delete, false);
            addView(delete, new LayoutParams(WRAP, WRAP));
        }
    }
}
