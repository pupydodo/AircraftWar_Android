package edu.hitsz.application;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

import edu.hitsz.basic.AbstractFlyingObject;

/** 一帧完整的绘制数据。只复制贴图和坐标，网络线程不会接触游戏中的可变对象。 */
public record GameSnapshot(long seq, int backgroundOffset, int score, int hp, List<Item> objects) {
    public record Item(Sprite sprite, int x, int y) { }

    public GameSnapshot {
        objects = Collections.unmodifiableList(new ArrayList<>(objects));
    }

    /** 玩家绘制和快照采集使用相同图层顺序，避免重叠时画面不一致。 */
    static void inDrawingOrder(Game game, Consumer<AbstractFlyingObject> visit) {
        game.getEnemyBullets().forEach(visit);
        game.getHeroBullets().forEach(visit);
        game.getEnemyAircrafts().forEach(visit);
        game.getProps().forEach(visit);
        visit.accept(game.getHero());
    }

    static GameSnapshot capture(long seq, int backgroundOffset, Game game) {
        List<Item> items = new ArrayList<>();
        inDrawingOrder(game, object -> items.add(new Item(
                object.getSprite(), object.getLocationX(), object.getLocationY())));
        return new GameSnapshot(seq, backgroundOffset, game.getScore(), game.getHero().getHp(), items);
    }

    public String toJson() throws JSONException {
        JSONArray items = new JSONArray();
        for (Item item : objects) {
            items.put(new JSONArray().put(item.sprite().name()).put(item.x()).put(item.y()));
        }
        return new JSONObject().put("type", "FRAME").put("seq", seq)
                .put("backgroundOffset", backgroundOffset).put("score", score)
                .put("hp", hp).put("objects", items).toString();
    }

    public static GameSnapshot fromJson(JSONObject json) throws JSONException {
        long seq = json.getLong("seq");
        int offset = json.getInt("backgroundOffset");
        int score = json.getInt("score");
        int hp = json.getInt("hp");
        JSONArray items = json.getJSONArray("objects");
        if (!"FRAME".equals(json.getString("type")) || seq < 1 || offset < 0 || offset >= Game.HEIGHT
                || score < 0 || hp < 0 || items.length() > 1024) {
            throw new JSONException("无效的观战帧");
        }
        List<Item> objects = new ArrayList<>(items.length());
        int heroes = 0;
        for (int i = 0; i < items.length(); i++) {
            JSONArray item = items.getJSONArray(i);
            if (item.length() != 3) {
                throw new JSONException("无效的物体数据");
            }
            Sprite sprite;
            try {
                sprite = Sprite.valueOf(item.getString(0));
            } catch (IllegalArgumentException error) {
                throw new JSONException("未知贴图");
            }
            if (sprite == Sprite.HERO) {
                heroes++;
            }
            objects.add(new Item(sprite, item.getInt(1), item.getInt(2)));
        }
        if (heroes != 1) {
            throw new JSONException("观战帧应包含一架英雄机");
        }
        return new GameSnapshot(seq, offset, score, hp, objects);
    }
}
