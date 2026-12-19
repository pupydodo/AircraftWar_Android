package edu.hitsz.application;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.view.View;

import edu.hitsz.aircraftwar.R;

/** 只绘制收到的最新完整画面，不运行本地对局，也不处理玩家输入。 */
@SuppressLint("ViewConstructor")
final class SpectateView extends View {
    private final GameRenderer renderer;
    private GameRenderer.Viewport viewport;
    private GameSnapshot frame;

    SpectateView(Context context, Difficulty difficulty) {
        super(context);
        renderer = new GameRenderer(getResources(), difficulty);
        setContentDescription(context.getString(R.string.spectate_area));
    }

    void showFrame(GameSnapshot next) {
        if (frame == null || next.seq() > frame.seq()) {
            frame = next;
            invalidate();
        }
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        viewport = new GameRenderer.Viewport(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (frame == null || viewport == null) {
            canvas.drawColor(GameRenderer.SURROUND_COLOR);
        } else {
            renderer.draw(canvas, viewport, frame);
        }
    }
}
