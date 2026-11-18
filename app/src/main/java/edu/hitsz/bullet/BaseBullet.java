package edu.hitsz.bullet;

import edu.hitsz.application.Game;
import edu.hitsz.application.Sprite;
import edu.hitsz.basic.AbstractFlyingObject;
import edu.hitsz.observer.Observer;

/** Common movement for friendly and enemy projectiles. */
public abstract class BaseBullet extends AbstractFlyingObject implements Observer {
    private final int power;

    protected BaseBullet(Sprite sprite, int locationX, int locationY, int speedX, int speedY, int power) {
        super(sprite, locationX, locationY, speedX, speedY);
        this.power = power;
    }

    @Override
    public void forward() {
        super.forward();
        if (locationX <= 0 || locationX >= Game.WIDTH || locationY <= 0 || locationY >= Game.HEIGHT) {
            vanish();
        }
    }

    public int getPower() {
        return power;
    }

    @Override
    public void update(String propType) {
        if (this instanceof EnemyBullet) {
            if ("Bomb".equals(propType)) {
                vanish();
            } else if ("Freeze".equals(propType)) {
                affectMovement(5_000 / Game.TICK_MILLIS, 0);
            }
        }
    }
}
