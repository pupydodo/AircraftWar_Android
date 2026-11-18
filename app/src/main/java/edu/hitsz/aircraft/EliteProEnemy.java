package edu.hitsz.aircraft;

import edu.hitsz.application.Game;
import edu.hitsz.application.Sprite;
import edu.hitsz.strategy.ScatterShootStrategy;

public class EliteProEnemy extends AbstractAircraft {
    public EliteProEnemy(int locationX, int locationY, int speedX, int speedY, int hp) {
        super(Sprite.ELITE_PRO, locationX, locationY, speedX, speedY, hp);
        this.shootNum = 3;
        this.power = 30;
        this.direction = 1;
        this.shootStrategy = new ScatterShootStrategy();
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
        if ("Bomb".equals(propType)) {
            // 王牌敌机：掉血(扣30)
            this.decreaseHp(30);
        } else if ("Freeze".equals(propType)) {
            // 王牌敌机：减速 5s 后恢复
            temporarySlowDown(5, 0.5);
        }
    }
}
