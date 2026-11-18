package edu.hitsz.aircraft;
import edu.hitsz.application.Game;
public class BossEnemyFactory implements EnemyFactory {
    @Override
    public AbstractAircraft createEnemy() {
        return new BossEnemy(
                Game.WIDTH / 2,
                (int) (Game.HEIGHT * 0.1),
                5,
                0,
                500
        );
    }
}