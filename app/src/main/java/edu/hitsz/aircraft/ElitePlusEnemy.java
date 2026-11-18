package edu.hitsz.aircraft;

import edu.hitsz.application.Game;
import edu.hitsz.application.Sprite;
import edu.hitsz.strategy.DirectShootStrategy;

public class ElitePlusEnemy extends AbstractAircraft {
    public ElitePlusEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(Sprite.ELITE_PLUS, locationX, locationY, speedX, speedY, hp);
        this.shootNum = 2;
        this.power = 30;
        this.direction = 1;
        this.shootStrategy = new DirectShootStrategy();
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
            // 精锐敌机：静止 3s 后恢复
            temporaryFreeze(3);
        }
    }
}
