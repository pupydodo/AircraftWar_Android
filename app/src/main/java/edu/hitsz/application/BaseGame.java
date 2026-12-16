package edu.hitsz.application;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.ViewConfiguration;

import java.util.EnumMap;
import java.util.Map;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.basic.AbstractFlyingObject;

/**
 * Owns the SurfaceView loop. MainActivity constructs the view with the session settings.
 * Only the render thread moves the game objects or draws them.
 */
@SuppressLint("ViewConstructor")
public final class BaseGame extends SurfaceView implements SurfaceHolder.Callback, Runnable {
    private static final int SURROUND_COLOR = 0xff08111f;
    private static final int NO_POINTER = -1;

    private final Game game;
    private final GameAudio audio;
    public interface GameOverListener {
        void onGameOver(int score, int durationSeconds);
    }

    private final GameOverListener listener;
    private long playedMillis;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Bitmap background;
    private final Map<Sprite, Bitmap> sprites;
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint hudPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF backgroundBounds = new RectF();
    private final Queue<DragDelta> pendingDrags = new ConcurrentLinkedQueue<>();
    private final float touchSlopSquared;

    private volatile Viewport viewport;
    private volatile boolean finished;
    private Thread renderThread;
    private int activePointer = NO_POINTER;
    private float dragStartX;
    private float dragStartY;
    private int dragX;
    private int dragY;
    private boolean dragging;
    private boolean resumed;
    private boolean released;
    private int backgroundOffset;
    private boolean bossActive;

    public BaseGame(Context context, Difficulty difficulty, boolean soundEnabled,
                    GameOverListener listener) {
        super(context);
        this.listener = listener;
        game = Game.create(difficulty);
        audio = new GameAudio(context, soundEnabled);
        int touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        touchSlopSquared = touchSlop * touchSlop;
        game.setSoundListener(sound -> ui.post(() -> {
            if (resumed && !released) {
                audio.play(sound);
            }
        }));

        background = decode(switch (difficulty) {
            case EASY -> R.drawable.bg;
            case NORMAL -> R.drawable.bg2;
            case HARD -> R.drawable.bg3;
        });
        sprites = new EnumMap<>(Sprite.class);
        for (Sprite sprite : Sprite.values()) {
            sprites.put(sprite, decode(spriteResource(sprite)));
        }

        hudPaint.setColor(Color.WHITE);
        hudPaint.setTextSize(24);
        hudPaint.setTypeface(Typeface.DEFAULT_BOLD);
        hudPaint.setShadowLayer(3, 0, 2, Color.BLACK);
        setContentDescription(context.getString(R.string.game_play_area));
        setFocusable(true);
        getHolder().addCallback(this);
    }

    public void resume() {
        resumed = true;
        startRendering();
    }

    public void pause() {
        resumed = false;
        stopRendering();
        audio.setActive(false);
    }

    public void release() {
        if (released) {
            return;
        }
        released = true;
        pause();
        getHolder().removeCallback(this);
        ui.removeCallbacksAndMessages(null);
        audio.release();
    }

    @Override
    public void surfaceCreated(SurfaceHolder holder) {
        // surfaceChanged supplies the initial buffer size.
    }

    @Override
    public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
        if (width > 0 && height > 0) {
            activePointer = NO_POINTER;
            viewport = new Viewport(width, height);
            startRendering();
        }
    }

    @Override
    public void surfaceDestroyed(SurfaceHolder holder) {
        stopRendering();
        viewport = null;
        if (!finished) {
            audio.setActive(false);
        }
    }

    /** 在游戏页已恢复、SurfaceView 已取得有效尺寸时，尝试启动游戏线程。 */
    private void startRendering() {
        if (!resumed || released || finished || viewport == null || renderThread != null) {
            return;
        }
        renderThread = new Thread(this, "AircraftWar-Render");
        renderThread.start();
        audio.setActive(true);
    }

    private void stopRendering() {
        activePointer = NO_POINTER;
        pendingDrags.clear();
        if (renderThread == null) {
            return;
        }
        renderThread.interrupt();
        boolean interrupted = false;
        while (renderThread.isAlive()) {
            try {
                renderThread.join();
            } catch (InterruptedException exception) {
                interrupted = true;
            }
        }
        renderThread = null;
        if (interrupted) {
            Thread.currentThread().interrupt();
        }
    }

    /** 在游戏线程中逐帧处理输入、推进对局并绘制画面。英雄机阵亡时，将最终得分交给主线程上的结束回调。 */
    @Override
    public void run() {
        // 恢复游戏会重新启动渲染线程，每次只累计当前前台片段的时长。
        long startedAt = SystemClock.uptimeMillis();
        while (!Thread.currentThread().isInterrupted()) {
            long frameStart = SystemClock.uptimeMillis();
            DragDelta drag;
            while ((drag = pendingDrags.poll()) != null) {
                game.moveHeroBy(drag.x(), drag.y());
            }

            // 先推进对局逻辑，让本帧绘制和阵亡判断都使用更新后的状态。
            game.tick();
            backgroundOffset = (backgroundOffset + 1) % Game.HEIGHT;
            drawFrame(viewport);

            if (game.isGameOver()) {
                finished = true;
                int finalScore = game.getScore();
                int seconds = (int) ((playedMillis + SystemClock.uptimeMillis() - startedAt) / 1000);
                // 把结束回调交给主线程执行，因为回调会更新结算界面。
                ui.post(() -> {
                    if (!released) {
                        audio.gameOver();
                        listener.onGameOver(finalScore, seconds);
                    }
                });
                return;
            }

            boolean currentBossActive = game.isBossActive();
            if (bossActive != currentBossActive) {
                bossActive = currentBossActive;
                ui.post(() -> {
                    if (!released && !finished) {
                        audio.setBossActive(currentBossActive);
                    }
                });
            }

            long remaining = Game.TICK_MILLIS - (SystemClock.uptimeMillis() - frameStart);
            if (remaining > 0) {
                try {
                    Thread.sleep(remaining);
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }
        }
        playedMillis += SystemClock.uptimeMillis() - startedAt;
    }

    private void drawFrame(Viewport frameViewport) {
        SurfaceHolder holder = getHolder();
        Canvas canvas = holder.lockCanvas();
        if (canvas == null) {
            return;
        }
        try {
            canvas.drawColor(SURROUND_COLOR);
            canvas.save();
            canvas.translate(frameViewport.left, frameViewport.top);
            canvas.scale(frameViewport.scale, frameViewport.scale);
            canvas.clipRect(0, 0, Game.WIDTH, Game.HEIGHT);
            drawBackground(canvas, backgroundOffset - Game.HEIGHT);
            drawBackground(canvas, backgroundOffset);
            drawObjects(canvas, game.getEnemyBullets());
            drawObjects(canvas, game.getHeroBullets());
            drawObjects(canvas, game.getEnemyAircrafts());
            drawObjects(canvas, game.getProps());
            drawObject(canvas, game.getHero());
            canvas.drawText(getResources().getString(R.string.game_hud_score, game.getScore()),
                    14, 31, hudPaint);
            canvas.drawText(getResources().getString(R.string.game_hud_life, game.getHero().getHp()),
                    14, 60, hudPaint);
            canvas.restore();
        } finally {
            holder.unlockCanvasAndPost(canvas);
        }
    }

    private void drawBackground(Canvas canvas, int top) {
        backgroundBounds.set(0, top, Game.WIDTH, top + Game.HEIGHT);
        canvas.drawBitmap(background, null, backgroundBounds, bitmapPaint);
    }

    private void drawObjects(Canvas canvas, Iterable<? extends AbstractFlyingObject> objects) {
        for (AbstractFlyingObject object : objects) {
            drawObject(canvas, object);
        }
    }

    private void drawObject(Canvas canvas, AbstractFlyingObject object) {
        Bitmap bitmap = sprites.get(object.getSprite());
        canvas.drawBitmap(bitmap, object.getLocationX() - bitmap.getWidth() / 2f,
                object.getLocationY() - bitmap.getHeight() / 2f, bitmapPaint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        Viewport touchViewport = viewport;
        if (touchViewport == null || !resumed || finished) {
            return false;
        }
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN -> {
                activePointer = event.getPointerId(0);
                dragStartX = event.getX(0);
                dragStartY = event.getY(0);
                dragX = 0;
                dragY = 0;
                dragging = false;
            }
            case MotionEvent.ACTION_MOVE -> {
                int index = event.findPointerIndex(activePointer);
                if (index >= 0) {
                    updateDrag(event, index, touchViewport.scale);
                }
            }
            case MotionEvent.ACTION_POINTER_UP -> {
                int index = event.getActionIndex();
                if (event.getPointerId(index) == activePointer) {
                    if (dragging) {
                        updateDrag(event, index, touchViewport.scale);
                    }
                    activePointer = NO_POINTER;
                }
            }
            case MotionEvent.ACTION_UP -> {
                if (activePointer == event.getPointerId(0)) {
                    if (dragging) {
                        updateDrag(event, 0, touchViewport.scale);
                    } else {
                        performClick();
                    }
                }
                activePointer = NO_POINTER;
            }
            case MotionEvent.ACTION_CANCEL -> activePointer = NO_POINTER;
            default -> { }
        }
        return true;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private void updateDrag(MotionEvent event, int index, float scale) {
        float offsetX = event.getX(index) - dragStartX;
        float offsetY = event.getY(index) - dragStartY;
        if (!dragging && offsetX * offsetX + offsetY * offsetY <= touchSlopSquared) {
            return;
        }
        dragging = true;

        // 先把整段拖动转换成游戏坐标，再取增量，避免逐次取整丢失微小位移。
        int nextX = Math.round(offsetX / scale);
        int nextY = Math.round(offsetY / scale);
        if (nextX != dragX || nextY != dragY) {
            pendingDrags.add(new DragDelta(nextX - dragX, nextY - dragY));
            dragX = nextX;
            dragY = nextY;
        }
    }

    private Bitmap decode(int resource) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inScaled = false;
        return BitmapFactory.decodeResource(getResources(), resource, options);
    }

    private static int spriteResource(Sprite sprite) {
        return switch (sprite) {
            case HERO -> R.drawable.hero;
            case BOSS -> R.drawable.boss;
            case BULLET_ENEMY -> R.drawable.bullet_enemy;
            case BULLET_HERO -> R.drawable.bullet_hero;
            case ELITE -> R.drawable.elite;
            case ELITE_PLUS -> R.drawable.elite_plus;
            case ELITE_PRO -> R.drawable.elite_pro;
            case MOB -> R.drawable.mob;
            case PROP_BLOOD -> R.drawable.prop_blood;
            case PROP_BOMB -> R.drawable.prop_bomb;
            case PROP_BULLET -> R.drawable.prop_bullet;
            case PROP_BULLET_PLUS -> R.drawable.prop_bullet_plus;
            case PROP_FREEZE -> R.drawable.prop_freeze;
        };
    }

    private record DragDelta(int x, int y) { }

    private static final class Viewport {
        private final float scale;
        private final float left;
        private final float top;

        Viewport(int width, int height) {
            scale = Math.min(width / (float) Game.WIDTH, height / (float) Game.HEIGHT);
            left = (width - Game.WIDTH * scale) / 2;
            top = (height - Game.HEIGHT * scale) / 2;
        }
    }
}
