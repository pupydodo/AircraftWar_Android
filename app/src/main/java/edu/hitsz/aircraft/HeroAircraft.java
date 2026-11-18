package edu.hitsz.aircraft;

import edu.hitsz.application.Game;
import edu.hitsz.application.Sprite;
import edu.hitsz.strategy.DirectShootStrategy;
import edu.hitsz.strategy.ShootStrategy;

/** The player moves the hero aircraft directly. */
public class HeroAircraft extends AbstractAircraft {
    private static final int BULLET_SUPPLY_TICKS = 12_000 / Game.TICK_MILLIS;
    private static final int DEFAULT_SHOOT_NUM = 1;
    private static final int DEFAULT_POWER = 30;

    private final ShootStrategy directShootStrategy = new DirectShootStrategy();
    private int remainingSupplyTicks;

    public HeroAircraft(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(Sprite.HERO, locationX, locationY, speedX, speedY, hp);
        shootNum = DEFAULT_SHOOT_NUM;
        power = DEFAULT_POWER;
        direction = -1;
        shootStrategy = directShootStrategy;
    }

    public void applyBulletSupply(ShootStrategy strategy, int bulletCount) {
        shootStrategy = strategy;
        shootNum = bulletCount;
        remainingSupplyTicks = BULLET_SUPPLY_TICKS;
    }

    @Override
    public void forward() {
        if (remainingSupplyTicks > 0 && --remainingSupplyTicks == 0) {
            shootStrategy = directShootStrategy;
            shootNum = DEFAULT_SHOOT_NUM;
        }
    }
}
