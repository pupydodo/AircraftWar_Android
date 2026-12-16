package edu.hitsz.application;

/** 两种榜单共用的显示数据。本地记录没有游戏时长，时间为结束时间，在线榜则为提交时间。 */
public record ScoreEntry(long id, String player, int score, long timestamp, Integer duration) {
    public boolean isOnline() {
        return duration != null;
    }
}
