package edu.hitsz.application;

public class NormalGame extends Game {

    private long nextIncrease = 5_000;

    public NormalGame() {
        super(20, 30);
    }

    @Override
    protected boolean allowBoss() {
        return true;
    }

    @Override
    protected int getBossHp() {
        return 500;
    }

    @Override
    protected void updateDifficultyOverTime() {
        // 普通难度：随时间逐步提升敌机产生周期、敌机速度、敌机血量
        if (gameTime >= nextIncrease) {
            nextIncrease += 5_000;
            enemySpawnCycle = Math.max(10, enemySpawnCycle - 0.5);
            enemyHpBoost += 10;
            enemySpeedYBoost++;
        }
    }
}
