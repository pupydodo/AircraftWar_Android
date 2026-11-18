package edu.hitsz.aircraft;

import edu.hitsz.application.Game;
import edu.hitsz.application.Sprite;

public interface EnemyFactory {
    AbstractAircraft createEnemy();

    default int randomSpawnX(Sprite sprite) {
        int margin = (sprite.getWidth() + 1) / 2;
        return margin + (int) (Math.random() * (Game.WIDTH - 2 * margin + 1));
    }
}
