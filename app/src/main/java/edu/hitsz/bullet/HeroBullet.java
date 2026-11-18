package edu.hitsz.bullet;

import edu.hitsz.application.Sprite;

/**
 * 英雄机子弹
 * @Author hitsz
 */
public class HeroBullet extends BaseBullet {

    public HeroBullet(int locationX, int locationY, int speedX, int speedY, int power) {
        super(Sprite.BULLET_HERO, locationX, locationY, speedX, speedY, power);
    }

}
