package edu.hitsz.network;

import android.util.Log;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;
import okhttp3.ResponseBody;

public final class GameServer {
    private static final String BASE_URL = "http://10.0.2.2:18085";
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .callTimeout(5, TimeUnit.SECONDS)
            .build();

    private GameServer() {}

    /** 在后台检查服务标识，避免把同一端口上的其他服务误判为游戏服务器。 */
    public static Call checkHealth(Consumer<Boolean> onResult) {
        Request request = new Request.Builder().url(BASE_URL + "/api/health").build();
        Call call = CLIENT.newCall(request);
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException error) {
                if (!call.isCanceled()) {
                    Log.w("GameServer", "连接检查失败", error);
                }
                onResult.accept(false);
            }

            @Override
            public void onResponse(Call call, Response response) {
                boolean healthy = false;
                try (response) {
                    ResponseBody body = response.body();
                    if (response.isSuccessful() && body != null) {
                        JSONObject json = new JSONObject(body.string());
                        healthy = "aircraftwar".equals(json.optString("service"))
                                && "ok".equals(json.optString("status"));
                    }
                } catch (IOException | JSONException error) {
                    Log.w("GameServer", "无法解析服务器响应", error);
                }
                onResult.accept(healthy);
            }
        });
        return call;
    }
}
