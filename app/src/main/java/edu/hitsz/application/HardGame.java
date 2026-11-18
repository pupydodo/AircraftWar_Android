package edu.hitsz.application;

public class HardGame extends Game {

    private int bossHp = 500;
    private long nextIncrease = 5_000;

    public HardGame() {
        super(15, 25);
    }

    @Override
    protected boolean allowBoss() {
        return true;
    }

    @Override
    protected int getBossHp() {
        int currentHp = bossHp;
        bossHp += 200; // 困难难度：每次召唤 Boss 机时，会提升其血量。
        return currentHp;
    }

    @Override
    protected void updateDifficultyOverTime() {
        // 困难难度：随时间逐步提升敌机产生周期、敌机速度、敌机血量，同时提升英雄机射击周期与敌机射击周期
        if (gameTime >= nextIncrease) {
            nextIncrease += 5_000;
            enemySpawnCycle = Math.max(8, enemySpawnCycle - 1);
            shootCycle = Math.max(2, shootCycle - 0.2);
            enemyShootCycle = Math.max(15, enemyShootCycle - 1);
            enemyHpBoost += 20;
            enemySpeedYBoost += 2;
        }
    }
}
