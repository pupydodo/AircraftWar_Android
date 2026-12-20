package edu.hitsz.application;

/** 单个玩家在一帧结束时的状态。HP 为零即阵亡，避免在本机维护两套生死标记。 */
public record BattleState(int score, int hp) {
    public static final BattleState INITIAL = new BattleState(0, Game.HERO_MAX_HP);

    public boolean dead() {
        return hp == 0;
    }
}
