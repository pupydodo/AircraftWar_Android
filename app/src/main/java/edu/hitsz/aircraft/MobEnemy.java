package edu.hitsz.aircraft;

import edu.hitsz.application.Game;
import edu.hitsz.application.Sprite;

/**
 * 普通敌机
 * 不可射击、不掉落道具
 * @author hitsz
 */
public class MobEnemy extends AbstractAircraft {

    public MobEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(Sprite.MOB, locationX, locationY, speedX, speedY, hp);
    }

    @Override
    public void forward() {
        super.forward();
        // 判定 y 轴向下飞行出界
        if (locationY >= Game.HEIGHT) {
            vanish();
        }
    }

    @Override
    public void update(String propType) {
        super.update(propType);
        if ("Freeze".equals(propType)) {
            // 普通敌机：永久静止
            this.speedX = 0;
            this.speedY = 0;
        }
    }

}
