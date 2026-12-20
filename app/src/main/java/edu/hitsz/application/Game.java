package edu.hitsz.application;

import edu.hitsz.Props.AbstractProp;
import edu.hitsz.Props.BombProp;
import edu.hitsz.Props.SimplePropFactory;
import edu.hitsz.aircraft.AbstractAircraft;
import edu.hitsz.aircraft.BossEnemy;
import edu.hitsz.aircraft.BossEnemyFactory;
import edu.hitsz.aircraft.EliteEnemy;
import edu.hitsz.aircraft.EliteEnemyFactory;
import edu.hitsz.aircraft.ElitePlusEnemyFactory;
import edu.hitsz.aircraft.EliteProEnemyFactory;
import edu.hitsz.aircraft.EnemyFactory;
import edu.hitsz.aircraft.HeroAircraft;
import edu.hitsz.aircraft.MobEnemy;
import edu.hitsz.aircraft.MobEnemyFactory;
import edu.hitsz.basic.AbstractFlyingObject;
import edu.hitsz.bullet.BaseBullet;
import edu.hitsz.observer.Subject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Consumer;

/** Owns one game session. The caller runs ticks, input, and rendering on the same thread. */
public abstract class Game {
    public static final int HERO_MAX_HP = 300;
    public static final int WIDTH = 512;
    public static final int HEIGHT = 768;
    public static final int TICK_MILLIS = 40;

    private static final int ENEMY_LIMIT = 5;
    private static final int POINTS_PER_ENEMY = 10;
    private static final int POINTS_PER_BOSS_APPEARANCE = 500;
    private static final int HERO_COLLISION_DAMAGE = 40;
    private static final double ELITE_PROP_DROP_RATE = 0.3;

    public enum Sound { HIT, SUPPLY, BOMB }

    private final HeroAircraft hero = new HeroAircraft(
            WIDTH / 2, HEIGHT - Sprite.HERO.getHeight(), 0, 0, HERO_MAX_HP);
    private final List<AbstractAircraft> enemies = new ArrayList<>();
    private final List<BaseBullet> heroBullets = new ArrayList<>();
    private final List<BaseBullet> enemyBullets = new ArrayList<>();
    private final List<AbstractProp> props = new ArrayList<>();
    private final List<AbstractAircraft> enemyView = Collections.unmodifiableList(enemies);
    private final List<BaseBullet> heroBulletView = Collections.unmodifiableList(heroBullets);
    private final List<BaseBullet> enemyBulletView = Collections.unmodifiableList(enemyBullets);
    private final List<AbstractProp> propView = Collections.unmodifiableList(props);

    private final EnemyFactory mobFactory = new MobEnemyFactory();
    private final EnemyFactory eliteFactory = new EliteEnemyFactory();
    private final EnemyFactory elitePlusFactory = new ElitePlusEnemyFactory();
    private final EnemyFactory eliteProFactory = new EliteProEnemyFactory();
    private final EnemyFactory bossFactory = new BossEnemyFactory();

    private Consumer<Sound> soundListener = sound -> {};
    private int score;
    private int nextBossScore = POINTS_PER_BOSS_APPEARANCE;
    private BossEnemy boss;
    private int spawnCounter;
    private int heroShootCounter;
    private int enemyShootCounter;

    protected long gameTime;
    protected double enemySpawnCycle;
    protected double shootCycle = 5;
    protected int enemyShootCycle;
    protected int enemyHpBoost;
    protected int enemySpeedYBoost;

    public static Game create(Difficulty difficulty) {
        switch (difficulty) {
            case EASY:
                return new EasyGame();
            case HARD:
                return new HardGame();
            case NORMAL:
                return new NormalGame();
            default:
                throw new IllegalArgumentException("Unknown difficulty: " + difficulty);
        }
    }

    protected Game(int enemySpawnCycle, int enemyShootCycle) {
        this.enemySpawnCycle = enemySpawnCycle;
        this.enemyShootCycle = enemyShootCycle;
    }

    /** 推进一帧对局逻辑，处理移动、碰撞和道具，并更新分数与血量。 */
    public final void tick() {
        if (isGameOver()) {
            return;
        }

        gameTime += TICK_MILLIS;
        updateDifficultyOverTime();
        spawnEnemy();
        shoot();
        moveObjects();
        resolveHits();
        if (!isGameOver()) {
            collectProps();
        }
        removeInactiveObjects();
    }

    void moveHeroBy(int deltaX, int deltaY) {
        moveHero(hero.getLocationX() + deltaX, hero.getLocationY() + deltaY);
    }

    public void moveHero(float x, float y) {
        if (isGameOver()) {
            return;
        }
        float halfWidth = (hero.getWidth() + 1) / 2;
        float halfHeight = (hero.getHeight() + 1) / 2;
        hero.setLocation(
                Math.max(halfWidth, Math.min(WIDTH - halfWidth, x)),
                Math.max(halfHeight, Math.min(HEIGHT - halfHeight, y)));
    }

    public HeroAircraft getHero() {
        return hero;
    }

    public List<AbstractAircraft> getEnemyAircrafts() {
        return enemyView;
    }

    public List<BaseBullet> getHeroBullets() {
        return heroBulletView;
    }

    public List<BaseBullet> getEnemyBullets() {
        return enemyBulletView;
    }

    public List<AbstractProp> getProps() {
        return propView;
    }

    public int getScore() {
        return score;
    }

    public boolean isGameOver() {
        return hero.getHp() <= 0;
    }

    public boolean isBossActive() {
        return boss != null;
    }

    public void setSoundListener(Consumer<Sound> listener) {
        soundListener = Objects.requireNonNull(listener);
    }

    protected abstract boolean allowBoss();

    protected abstract int getBossHp();

    protected abstract void updateDifficultyOverTime();

    private void spawnEnemy() {
        if (++spawnCounter < enemySpawnCycle) {
            return;
        }
        spawnCounter = 0;
        if (enemies.size() >= ENEMY_LIMIT) {
            return;
        }

        if (allowBoss() && score >= nextBossScore && boss == null) {
            nextBossScore += POINTS_PER_BOSS_APPEARANCE;
            boss = (BossEnemy) bossFactory.createEnemy();
            boss.setHp(getBossHp());
            enemies.add(boss);
            return;
        }

        double roll = Math.random();
        EnemyFactory factory;
        if (roll < 0.4) {
            factory = mobFactory;
        } else if (roll < 0.7) {
            factory = eliteFactory;
        } else if (roll < 0.9) {
            factory = elitePlusFactory;
        } else {
            factory = eliteProFactory;
        }
        AbstractAircraft enemy = factory.createEnemy();
        enemy.setHp(enemy.getHp() + enemyHpBoost);
        enemy.setSpeedY(enemy.getSpeedY() + enemySpeedYBoost);
        enemies.add(enemy);
    }

    private void shoot() {
        if (++heroShootCounter >= shootCycle) {
            heroShootCounter = 0;
            heroBullets.addAll(hero.shoot());
        }
        if (++enemyShootCounter >= enemyShootCycle) {
            enemyShootCounter = 0;
            for (AbstractAircraft enemy : enemies) {
                enemyBullets.addAll(enemy.shoot());
            }
        }
    }

    private void moveObjects() {
        heroBullets.forEach(AbstractFlyingObject::forward);
        enemyBullets.forEach(AbstractFlyingObject::forward);
        enemies.forEach(AbstractFlyingObject::forward);
        props.forEach(AbstractFlyingObject::forward);
        hero.forward();
    }

    private void resolveHits() {
        for (BaseBullet bullet : enemyBullets) {
            if (!bullet.notValid() && hero.crash(bullet)) {
                hero.decreaseHp(bullet.getPower());
                bullet.vanish();
                soundListener.accept(Sound.HIT);
            }
        }

        for (BaseBullet bullet : heroBullets) {
            if (bullet.notValid()) {
                continue;
            }
            for (AbstractAircraft enemy : enemies) {
                if (!enemy.notValid() && enemy.crash(bullet)) {
                    enemy.decreaseHp(bullet.getPower());
                    bullet.vanish();
                    soundListener.accept(Sound.HIT);
                    if (enemy.notValid()) {
                        score += POINTS_PER_ENEMY;
                        dropProps(enemy);
                    }
                    break;
                }
            }
        }

        for (AbstractAircraft enemy : enemies) {
            if (isGameOver()) {
                break;
            }
            if (!enemy.notValid() && hero.crash(enemy)) {
                enemy.vanish();
                hero.decreaseHp(HERO_COLLISION_DAMAGE);
            }
        }
    }

    private void collectProps() {
        for (AbstractProp prop : props) {
            if (prop.notValid() || !hero.crash(prop)) {
                continue;
            }

            int enemiesBeforeBomb = 0;
            if (prop instanceof BombProp) {
                enemiesBeforeBomb = countActiveEnemies();
            }
            if (prop instanceof Subject) {
                registerTargets((Subject) prop);
            }
            prop.activate(hero);
            prop.vanish();
            if (prop instanceof BombProp) {
                score += POINTS_PER_ENEMY * (enemiesBeforeBomb - countActiveEnemies());
                soundListener.accept(Sound.BOMB);
            } else {
                soundListener.accept(Sound.SUPPLY);
            }
        }
    }

    private int countActiveEnemies() {
        int count = 0;
        for (AbstractAircraft enemy : enemies) {
            if (!enemy.notValid()) {
                count++;
            }
        }
        return count;
    }

    private void registerTargets(Subject subject) {
        for (AbstractAircraft enemy : enemies) {
            if (!enemy.notValid()) {
                subject.addObserver(enemy);
            }
        }
        for (BaseBullet bullet : enemyBullets) {
            if (!bullet.notValid()) {
                subject.addObserver(bullet);
            }
        }
    }

    private void removeInactiveObjects() {
        heroBullets.removeIf(AbstractFlyingObject::notValid);
        enemyBullets.removeIf(AbstractFlyingObject::notValid);
        enemies.removeIf(AbstractFlyingObject::notValid);
        props.removeIf(AbstractFlyingObject::notValid);
        if (boss != null && boss.notValid()) {
            boss = null;
        }
    }

    private void dropProps(AbstractAircraft enemy) {
        int x = enemy.getLocationX();
        int y = enemy.getLocationY();

        if (enemy instanceof BossEnemy) {
            for (int offset : new int[]{-30, 0, 30}) {
                double roll = Math.random();
                String type = roll < 0.33 ? "Blood" : roll < 0.66 ? "Bullet" : "BulletPlus";
                props.add(SimplePropFactory.createProp(type, x + offset, y));
            }
        } else if (!(enemy instanceof MobEnemy) && Math.random() < ELITE_PROP_DROP_RATE) {
            String[] types;
            if (enemy instanceof EliteEnemy) {
                types = new String[]{"Blood", "Bullet", "BulletPlus", "Bomb"};
            } else {
                types = new String[]{"Blood", "Bullet", "BulletPlus", "Bomb", "Freeze"};
            }
            String type = types[(int) (Math.random() * types.length)];
            props.add(SimplePropFactory.createProp(type, x, y));
        }
    }
}
