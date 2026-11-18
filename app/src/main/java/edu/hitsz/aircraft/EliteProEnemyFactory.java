package edu.hitsz.aircraft;

import edu.hitsz.application.Game;
import edu.hitsz.application.Sprite;

public class EliteProEnemyFactory implements EnemyFactory {
    @Override
    public AbstractAircraft createEnemy() {
        int speedX = Math.random() > 0.5 ? 5 : -5;
        return new EliteProEnemy(
                randomSpawnX(Sprite.ELITE_PRO),
                (int) (Math.random() * Game.HEIGHT * 0.05),
                speedX,
                10,
                90
        );
    }
}
