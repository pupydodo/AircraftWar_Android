CREATE TABLE IF NOT EXISTS ranks (
    id          INTEGER PRIMARY KEY,
    player_name TEXT NOT NULL,
    difficulty  TEXT NOT NULL CHECK (difficulty IN ('EASY', 'NORMAL', 'HARD')),
    score       INTEGER NOT NULL CHECK (score >= 0),
    duration    INTEGER NOT NULL CHECK (duration >= 0),
    created_at  INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS ranks_by_difficulty_score
    ON ranks (difficulty, score DESC, id ASC);
