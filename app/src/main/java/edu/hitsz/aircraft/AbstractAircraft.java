package edu.hitsz.aircraft;

import edu.hitsz.application.Game;
import edu.hitsz.application.Sprite;
import edu.hitsz.basic.AbstractFlyingObject;
import edu.hitsz.bullet.BaseBullet;
import edu.hitsz.observer.Observer;
import edu.hitsz.strategy.ShootStrategy;

import java.util.Collections;
import java.util.List;

/** Shared movement, health, and shooting behavior for aircraft. */
public abstract class AbstractAircraft extends AbstractFlyingObject implements Observer {
    protected int maxHp;
    protected int hp;
    protected int shootNum = 1;
    protected int power = 30;
    protected int direction = 1;
    protected ShootStrategy shootStrategy;

    protected AbstractAircraft(Sprite sprite, int locationX, int locationY, int speedX, int speedY, int hp) {
        super(sprite, locationX, locationY, speedX, speedY);
        this.maxHp = hp;
        this.hp = hp;
    }

    @Override
    public void forward() {
        int previousX = locationX;
        super.forward();
        if (locationX == previousX) {
            return;
        }
        int halfWidth = (getWidth() + 1) / 2;
        if (locationX <= halfWidth && speedX < 0) {
            locationX = halfWidth;
            speedX = -speedX;
        } else if (locationX >= Game.WIDTH - halfWidth && speedX > 0) {
            locationX = Game.WIDTH - halfWidth;
            speedX = -speedX;
        }
    }

    public void decreaseHp(int decrease) {
        hp -= decrease;
        if (hp <= 0) {
            hp = 0;
            vanish();
        }
    }

    public void increaseHp(int increase) {
        if (increase > 0) {
            hp = Math.min(hp + increase, maxHp);
        }
    }

    public void setHp(int hp) {
        this.maxHp = hp;
        this.hp = hp;
    }

    public int getHp() {
        return hp;
    }

    public int getShootNum() {
        return shootNum;
    }

    public void setShootNum(int shootNum) {
        this.shootNum = shootNum;
    }

    public int getPower() {
        return power;
    }

    public void setPower(int power) {
        this.power = power;
    }

    public int getDirection() {
        return direction;
    }

    public void setDirection(int direction) {
        this.direction = direction;
    }

    public void setShootStrategy(ShootStrategy strategy) {
        this.shootStrategy = strategy;
    }

    public ShootStrategy getShootStrategy() {
        return shootStrategy;
    }

    public List<BaseBullet> shoot() {
        return shootStrategy == null ? Collections.emptyList() : shootStrategy.doShoot(this);
    }

    @Override
    public void update(String propType) {
        if ("Bomb".equals(propType)) {
            vanish();
        }
    }

    protected final void temporaryFreeze(int seconds) {
        temporarySlowDown(seconds, 0);
    }

    protected final void temporarySlowDown(int seconds, double factor) {
        affectMovement(seconds * 1000 / Game.TICK_MILLIS, factor);
    }
}
