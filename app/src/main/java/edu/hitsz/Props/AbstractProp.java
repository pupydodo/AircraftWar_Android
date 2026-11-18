package edu.hitsz.Props;

import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.application.Game;
import edu.hitsz.application.Sprite;
import edu.hitsz.basic.AbstractFlyingObject;

/**
 * 道具基类
 */
public abstract class AbstractProp extends AbstractFlyingObject {

    protected AbstractProp(Sprite sprite, int locationX, int locationY, int speedX, int speedY) {
        super(sprite, locationX, locationY, speedX, speedY);
    }

    @Override
    public void forward() {
        super.forward();
        if (locationY >= Game.HEIGHT) {
            vanish();
        }
    }

    public abstract void activate(HeroAircraft heroAircraft);
}
