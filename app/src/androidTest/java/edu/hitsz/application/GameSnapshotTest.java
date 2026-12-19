package edu.hitsz.application;

import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.Canvas;

import androidx.test.platform.app.InstrumentationRegistry;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

public class GameSnapshotTest {
    @Test
    public void frameDoesNotChangeWhenTheGameMovesOn() throws Exception {
        Game game = Game.create(Difficulty.NORMAL);
        game.moveHero(120, 300);
        GameSnapshot frame = GameSnapshot.capture(1, 0, game);
        game.moveHeroBy(40, 50);
        game.tick();
        assertEquals(List.of(new GameSnapshot.Item(Sprite.HERO, 120, 300)), frame.objects());
        assertThrows(UnsupportedOperationException.class, () -> frame.objects().clear());
        assertEquals(frame, GameSnapshot.fromJson(new JSONObject(frame.toJson())));
    }

    @Test
    public void rejectsAnUnrenderableFrame() throws Exception {
        Game game = Game.create(Difficulty.EASY);
        JSONObject json = new JSONObject(GameSnapshot.capture(1, 0, game).toJson());
        json.getJSONArray("objects").getJSONArray(0).put(0, "UNKNOWN");
        assertThrows(JSONException.class, () -> GameSnapshot.fromJson(json));
        json.getJSONArray("objects").getJSONArray(0).put(0, Sprite.BOSS.name());
        assertThrows(JSONException.class, () -> GameSnapshot.fromJson(json));
    }

    @Test
    public void playerAndSpectatorDrawTheSamePixelsInAllModes() throws Exception {
        Resources resources = InstrumentationRegistry.getInstrumentation().getTargetContext().getResources();
        for (Difficulty mode : Difficulty.values()) {
            Game game = Game.create(mode);
            for (int i = 0; i < 60; i++) {
                game.tick();
            }
            GameSnapshot frame = GameSnapshot.capture(30, 60, game);
            GameSnapshot decoded = GameSnapshot.fromJson(new JSONObject(frame.toJson()));
            assertEquals(frame, decoded);
            GameRenderer renderer = new GameRenderer(resources, mode);
            for (int width : new int[]{360, 840}) {
                GameRenderer.Viewport viewport = new GameRenderer.Viewport(width, 640);
                Bitmap player = Bitmap.createBitmap(width, 640, Bitmap.Config.ARGB_8888);
                Bitmap viewer = Bitmap.createBitmap(width, 640, Bitmap.Config.ARGB_8888);
                renderer.draw(new Canvas(player), viewport, game, 60);
                renderer.draw(new Canvas(viewer), viewport, decoded);
                assertTrue(mode.name(), player.sameAs(viewer));
                player.recycle();
                viewer.recycle();
            }
        }
    }
}
