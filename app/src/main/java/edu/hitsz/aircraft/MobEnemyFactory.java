package edu.hitsz.aircraft;

import edu.hitsz.application.Game;
import edu.hitsz.application.Sprite;

public class MobEnemyFactory implements EnemyFactory {
    @Override
    public AbstractAircraft createEnemy() {
        return new MobEnemy(
                randomSpawnX(Sprite.MOB),
                (int) (Math.random() * Game.HEIGHT * 0.05),
                0,
                10,
                30
        );
    }
}
