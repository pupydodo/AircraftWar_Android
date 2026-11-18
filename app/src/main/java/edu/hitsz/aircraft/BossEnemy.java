package edu.hitsz.aircraft;

import edu.hitsz.application.Sprite;
import edu.hitsz.strategy.RingShootStrategy;

public class BossEnemy extends AbstractAircraft {

    public BossEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(Sprite.BOSS, locationX, locationY, speedX, speedY, hp);
        this.shootNum = 20;
        this.power = 30;
        this.direction = 1;
        this.shootStrategy = new RingShootStrategy();
    }

    @Override
    public void update(String propType) {
        // Boss敌机：不受影响
    }

}
