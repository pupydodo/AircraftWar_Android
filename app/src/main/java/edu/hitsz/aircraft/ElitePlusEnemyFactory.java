package edu.hitsz.aircraft;

import edu.hitsz.application.Game;
import edu.hitsz.application.Sprite;

public class ElitePlusEnemyFactory implements EnemyFactory {
    @Override
    public AbstractAircraft createEnemy() {
        int speedX = Math.random() > 0.5 ? 5 : -5;
        return new ElitePlusEnemy(
                randomSpawnX(Sprite.ELITE_PLUS),
                (int) (Math.random() * Game.HEIGHT * 0.05),
                speedX,
                10,
                60
        );
    }
}
