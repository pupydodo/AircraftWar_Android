package edu.hitsz.application;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

final class LeaderboardStore extends SQLiteOpenHelper {
    private static final String TABLE = "scores";

    LeaderboardStore(Context context) {
        super(context.getApplicationContext(), "leaderboard.db", null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE scores (id INTEGER PRIMARY KEY, difficulty TEXT NOT NULL, "
                + "player TEXT NOT NULL, score INTEGER NOT NULL, played_at INTEGER NOT NULL)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("No migration from " + oldVersion + " to " + newVersion);
    }

    void add(Difficulty difficulty, String player, int score, long playedAt) {
        ContentValues values = new ContentValues();
        values.put("difficulty", difficulty.name());
        values.put("player", player);
        values.put("score", score);
        values.put("played_at", playedAt);
        getWritableDatabase().insertOrThrow(TABLE, null, values);
    }

    /** 查询指定难度的成绩，按分数降序排列，同分时按记录 ID 升序排列。 */
    List<Entry> getScores(Difficulty difficulty) {
        List<Entry> scores = new ArrayList<>();
        try (Cursor cursor = getReadableDatabase().query(TABLE,
                new String[]{"id", "player", "score", "played_at"},
                "difficulty = ?", new String[]{difficulty.name()}, null, null, "score DESC, id ASC")) {
            while (cursor.moveToNext()) {
                scores.add(new Entry(cursor.getLong(0), cursor.getString(1),
                        cursor.getInt(2), cursor.getLong(3)));
            }
        }
        return scores;
    }

    void delete(Difficulty difficulty, long id) {
        getWritableDatabase().delete(TABLE, "difficulty = ? AND id = ?",
                new String[]{difficulty.name(), Long.toString(id)});
    }

    static final class Entry {
        final long id;
        final String player;
        final int score;
        final long playedAt;

        Entry(long id, String player, int score, long playedAt) {
            this.id = id;
            this.player = player;
            this.score = score;
            this.playedAt = playedAt;
        }
    }
}
