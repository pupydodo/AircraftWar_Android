package edu.hitsz.server.rank;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class RankRepository {
    private static final RowMapper<RankEntry> ROW_MAPPER = (row, rowNumber) -> new RankEntry(
            row.getLong("id"),
            row.getString("player_name"),
            Difficulty.valueOf(row.getString("difficulty")),
            row.getInt("score"),
            row.getInt("duration"),
            row.getLong("created_at"));

    private final JdbcTemplate database;

    public RankRepository(JdbcTemplate database) {
        this.database = database;
    }

    public RankEntry save(RankSubmission submission) {
        // 由 SQLite 直接返回本次插入的记录，避免并发时查到另一名玩家的成绩。
        String sql = """
                INSERT INTO ranks (player_name, difficulty, score, duration, created_at)
                VALUES (?, ?, ?, ?, ?)
                RETURNING id, player_name, difficulty, score, duration, created_at
                """;
        return database.queryForObject(sql, ROW_MAPPER,
                submission.playerName().strip(), submission.difficulty().name(),
                submission.score(), submission.duration(), System.currentTimeMillis());
    }

    public List<RankEntry> findByDifficulty(Difficulty difficulty) {
        // 与本地榜一致，同分时优先显示先写入的成绩。
        String sql = """
                SELECT id, player_name, difficulty, score, duration, created_at
                FROM ranks
                WHERE difficulty = ?
                ORDER BY score DESC, id ASC
                """;
        return database.query(sql, ROW_MAPPER, difficulty.name());
    }
}
