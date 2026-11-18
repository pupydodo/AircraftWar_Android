package edu.hitsz.Props;

import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.application.Sprite;
import edu.hitsz.strategy.ScatterShootStrategy;

public class BulletProp extends AbstractProp {
    public BulletProp(int locationX, int locationY, int speedX, int speedY) {
        super(Sprite.PROP_BULLET, locationX, locationY, speedX, speedY);
    }

    @Override
    public void activate(HeroAircraft heroAircraft) {
        heroAircraft.applyBulletSupply(new ScatterShootStrategy(), 3);
    }
}
