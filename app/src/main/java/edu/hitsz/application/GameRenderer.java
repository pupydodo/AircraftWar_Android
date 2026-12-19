package edu.hitsz.application;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;

import java.util.EnumMap;
import java.util.Map;

import edu.hitsz.aircraftwar.R;

/** 玩家和观众复用绘制逻辑，各自按本机可用区域缩放游戏坐标。 */
final class GameRenderer {
    static final int SURROUND_COLOR = 0xff08111f;

    static final class Viewport {
        final float scale;
        final float left;
        final float top;

        Viewport(int width, int height) {
            scale = Math.min(width / (float) Game.WIDTH, height / (float) Game.HEIGHT);
            left = (width - Game.WIDTH * scale) / 2;
            top = (height - Game.HEIGHT * scale) / 2;
        }
    }

    private final Resources resources;
    private final Bitmap background;
    private final Map<Sprite, Bitmap> sprites = new EnumMap<>(Sprite.class);
    private final Paint bitmapPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint hudPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF backgroundBounds = new RectF();

    GameRenderer(Resources resources, Difficulty difficulty) {
        this.resources = resources;
        background = decode(switch (difficulty) {
            case EASY -> R.drawable.bg;
            case NORMAL -> R.drawable.bg2;
            case HARD -> R.drawable.bg3;
        });
        for (Sprite sprite : Sprite.values()) {
            sprites.put(sprite, decode(spriteResource(sprite)));
        }
        hudPaint.setColor(Color.WHITE);
        hudPaint.setTextSize(24);
        hudPaint.setTypeface(Typeface.DEFAULT_BOLD);
        hudPaint.setShadowLayer(3, 0, 2, Color.BLACK);
    }

    /** 直接读取本局对象，普通单机模式不需要构造快照。 */
    void draw(Canvas canvas, Viewport viewport, Game game, int backgroundOffset) {
        draw(canvas, viewport, game, backgroundOffset, false);
    }

    void draw(Canvas canvas, Viewport viewport, Game game, int backgroundOffset, boolean scoreInHeader) {
        begin(canvas, viewport, backgroundOffset);
        GameSnapshot.inDrawingOrder(game, object -> drawObject(canvas, object.getSprite(),
                object.getLocationX(), object.getLocationY()));
        finish(canvas, game.getScore(), game.getHero().getHp(), scoreInHeader);
    }

    void draw(Canvas canvas, Viewport viewport, GameSnapshot frame) {
        begin(canvas, viewport, frame.backgroundOffset());
        for (GameSnapshot.Item item : frame.objects()) {
            drawObject(canvas, item.sprite(), item.x(), item.y());
        }
        finish(canvas, frame.score(), frame.hp(), false);
    }

    private void begin(Canvas canvas, Viewport viewport, int backgroundOffset) {
        canvas.drawColor(SURROUND_COLOR);
        canvas.save();
        canvas.translate(viewport.left, viewport.top);
        canvas.scale(viewport.scale, viewport.scale);
        canvas.clipRect(0, 0, Game.WIDTH, Game.HEIGHT);
        drawBackground(canvas, backgroundOffset - Game.HEIGHT);
        drawBackground(canvas, backgroundOffset);
    }

    private void finish(Canvas canvas, int score, int hp, boolean scoreInHeader) {
        if (!scoreInHeader) {
            canvas.drawText(resources.getString(R.string.game_hud_score, score), 14, 31, hudPaint);
        }
        canvas.drawText(resources.getString(R.string.game_hud_life, hp), 14, scoreInHeader ? 31 : 60, hudPaint);
        canvas.restore();
    }

    private void drawBackground(Canvas canvas, int top) {
        backgroundBounds.set(0, top, Game.WIDTH, top + Game.HEIGHT);
        canvas.drawBitmap(background, null, backgroundBounds, bitmapPaint);
    }

    private void drawObject(Canvas canvas, Sprite sprite, int x, int y) {
        Bitmap bitmap = sprites.get(sprite);
        canvas.drawBitmap(bitmap, x - bitmap.getWidth() / 2f, y - bitmap.getHeight() / 2f, bitmapPaint);
    }

    private Bitmap decode(int resource) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inScaled = false;
        return BitmapFactory.decodeResource(resources, resource, options);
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
}
