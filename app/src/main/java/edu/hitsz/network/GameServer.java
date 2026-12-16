package edu.hitsz.network;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import edu.hitsz.application.Difficulty;
import edu.hitsz.application.ScoreEntry;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

public final class GameServer {
    private static final String BASE_URL = "http://10.0.2.2:18085";
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            // 分别设置超时，保证超时走失败回调，只有页面主动取消时才跳过回调。
            .connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .writeTimeout(5, TimeUnit.SECONDS)
            .build();

    private GameServer() {}

    public static Call checkHealth(Consumer<Boolean> onResult) {
        Request request = new Request.Builder().url(BASE_URL + "/api/health").build();
        return execute(request, 200, body -> {
            JSONObject json = new JSONObject(body);
            return "aircraftwar".equals(json.optString("service"))
                    && "ok".equals(json.optString("status"));
        }, onResult, () -> onResult.accept(false));
    }

    public static Call uploadScore(String name, Difficulty mode, int score, int duration,
                                   Runnable success, Runnable failure) {
        JSONObject json = new JSONObject(Map.of("playerName", name, "difficulty", mode.name(),
                "score", score, "duration", duration));
        Request request = new Request.Builder().url(BASE_URL + "/api/ranks")
                .post(RequestBody.create(json.toString(), MediaType.get("application/json")))
                .build();
        return execute(request, 201, body -> readEntry(new JSONObject(body), mode),
                entry -> success.run(), failure);
    }

    public static Call loadScores(Difficulty mode, Consumer<List<ScoreEntry>> success, Runnable failure) {
        Request request = new Request.Builder()
                .url(BASE_URL + "/api/ranks?difficulty=" + mode.name()).build();
        return execute(request, 200, body -> {
            JSONArray rows = new JSONArray(body);
            List<ScoreEntry> scores = new ArrayList<>();
            for (int i = 0; i < rows.length(); i++) {
                scores.add(readEntry(rows.getJSONObject(i), mode));
            }
            return scores;
        }, success, failure);
    }

    private static ScoreEntry readEntry(JSONObject row, Difficulty mode) throws JSONException {
        if (!mode.name().equals(row.getString("difficulty"))) {
            throw new JSONException("服务器返回的难度与当前榜单不一致");
        }
        return new ScoreEntry(row.getLong("id"), row.getString("playerName"), row.getInt("score"),
                row.getLong("createdAt"), row.getInt("duration"));
    }

    private interface Parser<T> {
        T parse(String body) throws JSONException;
    }

    /** 子线程读取并解析响应，主线程交付结果。离开页面后不再更新旧界面。 */
    private static <T> Call execute(Request request, int expectedCode, Parser<T> parser,
                                    Consumer<T> success, Runnable failure) {
        Call call = CLIENT.newCall(request);
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException error) {
                if (!call.isCanceled()) {
                    Log.w("GameServer", "请求失败", error);
                    deliver(failure);
                }
            }

            @Override
            public void onResponse(Call call, Response response) {
                try (response) {
                    ResponseBody body = response.body();
                    if (response.code() != expectedCode || body == null) {
                        deliver(failure);
                        return;
                    }
                    T value = parser.parse(body.string());
                    deliver(() -> success.accept(value));
                } catch (IOException | JSONException error) {
                    Log.w("GameServer", "无法解析服务器响应", error);
                    deliver(failure);
                }
            }

            private void deliver(Runnable action) {
                MAIN.post(() -> {
                    if (!call.isCanceled()) {
                        action.run();
                    }
                });
            }
        });
        return call;
    }
}
