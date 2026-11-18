package edu.hitsz.bullet;

import edu.hitsz.application.Sprite;

/**
 * 敌机子弹
 * @Author hitsz
 */
public class EnemyBullet extends BaseBullet {

    public EnemyBullet(int locationX, int locationY, int speedX, int speedY, int power) {
        super(Sprite.BULLET_ENEMY, locationX, locationY, speedX, speedY, power);
    }

}
