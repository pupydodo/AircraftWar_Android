package edu.hitsz.basic;

import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.application.Sprite;

/** A flying object's position is the center of its sprite. */
public abstract class AbstractFlyingObject {
    protected int locationX;
    protected int locationY;
    protected int speedX;
    protected int speedY;
    protected boolean isValid = true;

    private final Sprite sprite;
    private int affectedMovementTicks;
    private double movementFactor = 1;

    protected AbstractFlyingObject(Sprite sprite, int locationX, int locationY, int speedX, int speedY) {
        this.sprite = sprite;
        this.locationX = locationX;
        this.locationY = locationY;
        this.speedX = speedX;
        this.speedY = speedY;
    }

    public void forward() {
        locationX += (int) (speedX * movementFactor);
        locationY += getSpeedY();
        if (affectedMovementTicks > 0 && --affectedMovementTicks == 0) {
            movementFactor = 1;
        }
    }

    protected final void affectMovement(int ticks, double factor) {
        affectedMovementTicks = ticks;
        movementFactor = factor;
    }

    public boolean crash(AbstractFlyingObject other) {
        int widthSum = getWidth() + other.getWidth();
        // Aircraft only use the center half of their sprite for vertical collision detection.
        int height = this instanceof AbstractAircraft ? getHeight() / 2 : getHeight();
        int otherHeight = other instanceof AbstractAircraft ? other.getHeight() / 2 : other.getHeight();
        return Math.abs(other.locationX - locationX) < widthSum / 2
                && Math.abs(other.locationY - locationY) < (height + otherHeight) / 2;
    }

    public int getLocationX() {
        return locationX;
    }

    public int getLocationY() {
        return locationY;
    }

    public void setLocation(double locationX, double locationY) {
        this.locationX = (int) locationX;
        this.locationY = (int) locationY;
    }

    public int getSpeedY() {
        return (int) (speedY * movementFactor);
    }

    public void setSpeedY(int speedY) {
        this.speedY = speedY;
    }

    public final Sprite getSprite() {
        return sprite;
    }

    public final int getWidth() {
        return sprite.getWidth();
    }

    public final int getHeight() {
        return sprite.getHeight();
    }

    public void vanish() {
        isValid = false;
    }

    public boolean notValid() {
        return !isValid;
    }
}
