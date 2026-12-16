package edu.hitsz.server.rank;

/** duration 为游戏秒数，createdAt 为服务器接收成绩时的毫秒时间戳。 */
public record RankEntry(long id, String playerName, Difficulty difficulty,
                        int score, int duration, long createdAt) {
}
