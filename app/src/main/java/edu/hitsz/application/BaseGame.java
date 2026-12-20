package edu.hitsz.application;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.ViewConfiguration;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Consumer;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.application.GameRenderer.Viewport;

/**
 * Owns the SurfaceView loop. GameActivity constructs the view with the session settings.
 * Only the render thread moves the game objects or draws them.
 */
@SuppressLint("ViewConstructor")
public final class BaseGame extends SurfaceView implements SurfaceHolder.Callback, Runnable {
    private static final int SNAPSHOT_INTERVAL = 2;
    private static final int NO_POINTER = -1;

    private final Game game;
    private final GameAudio audio;
    public interface GameOverListener {
        void onGameOver(int score, int durationSeconds);
    }

    private final GameOverListener listener;
    private long playedMillis;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final GameRenderer renderer;
    private volatile Consumer<GameSnapshot> onFrame;
    private Consumer<BattleState> battleListener;
    private BattleState lastReported;
    private int streamTicks;
    private long snapshotSeq;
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
        this(context, difficulty, soundEnabled, listener, null);
    }

    BaseGame(Context context, Difficulty difficulty, boolean soundEnabled,
             GameOverListener listener, Consumer<GameSnapshot> onFrame) {
        super(context);
        this.listener = listener;
        this.onFrame = onFrame;
        game = Game.create(difficulty);
        audio = new GameAudio(context, soundEnabled);
        int touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        touchSlopSquared = touchSlop * touchSlop;
        game.setSoundListener(sound -> ui.post(() -> {
            if (resumed && !released) {
                audio.play(sound);
            }
        }));

        renderer = new GameRenderer(getResources(), difficulty);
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

    void stopSharing() {
        onFrame = null;
    }

    /** 对战开始前设置。投递首帧及分数或血量发生变化的帧，阵亡帧由结束回调一次性上报。 */
    void setBattleListener(Consumer<BattleState> listener) {
        battleListener = listener;
    }

    /** 主线程到时停机。release 等渲染线程退出并清除待处理回调后，才能安全读取最后一帧。 */
    BattleState freezeBattle() {
        release();
        return new BattleState(game.getScore(), game.getHero().getHp());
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

    /** 游戏线程只复制两个数值，主线程不直接读取正在变化的 Game 或英雄机。 */
    private void reportBattleState() {
        int score = game.getScore();
        int hp = game.getHero().getHp();
        if (lastReported != null && lastReported.score() == score && lastReported.hp() == hp) {
            return;
        }
        BattleState state = new BattleState(score, hp);
        lastReported = state;
        ui.post(() -> {
            if (!released) {
                battleListener.accept(state);
            }
        });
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

            // 首帧、此后每两帧以及阵亡帧各采集一次，暂停再恢复时继续本局序号。
            boolean gameOver = game.isGameOver();
            Consumer<GameSnapshot> capture = onFrame;
            if (capture != null && (streamTicks++ % SNAPSHOT_INTERVAL == 0 || gameOver)) {
                capture.accept(GameSnapshot.capture(++snapshotSeq, backgroundOffset, game));
            }
            if (!gameOver && battleListener != null) {
                reportBattleState();
            }

            if (gameOver) {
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
            renderer.draw(canvas, frameViewport, game, backgroundOffset, battleListener != null);
        } finally {
            holder.unlockCanvasAndPost(canvas);
        }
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

    private record DragDelta(int x, int y) { }
}
