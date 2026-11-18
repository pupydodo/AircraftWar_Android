package edu.hitsz.application;

/** Native sprite dimensions in the 512 × 768 game coordinate space. */
public enum Sprite {
    HERO(100, 83),
    BOSS(300, 200),
    BULLET_ENEMY(10, 18),
    BULLET_HERO(10, 25),
    ELITE(105, 68),
    ELITE_PLUS(105, 68),
    ELITE_PRO(100, 83),
    MOB(75, 50),
    PROP_BLOOD(33, 30),
    PROP_BOMB(34, 34),
    PROP_BULLET(35, 33),
    PROP_BULLET_PLUS(34, 34),
    PROP_FREEZE(35, 35);

    private final int width;
    private final int height;

    Sprite(int width, int height) {
        this.width = width;
        this.height = height;
    }

    public int getWidth() {
        return width;
    }

    public int getHeight() {
        return height;
    }
}
