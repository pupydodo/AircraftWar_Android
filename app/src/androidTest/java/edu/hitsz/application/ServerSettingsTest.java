package edu.hitsz.application;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;

import java.util.ArrayList;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.network.GameServer;
import edu.hitsz.network.ServerAddress;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assume.assumeNotNull;

public class ServerSettingsTest {
    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final Context context = instrumentation.getTargetContext();

    private ServerSettingsActivity open() {
        Intent intent = new Intent(context, ServerSettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return (ServerSettingsActivity) instrumentation.startActivitySync(intent);
    }

    private View find(ServerSettingsActivity activity, int label, int flags) {
        ArrayList<View> views = new ArrayList<>();
        activity.getWindow().getDecorView().findViewsWithText(views, context.getString(label), flags);
        assertEquals(context.getString(label), 1, views.size());
        return views.get(0);
    }

    private EditText address(ServerSettingsActivity activity) {
        return (EditText) find(activity, R.string.server_address, View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
    }

    private void click(ServerSettingsActivity activity, int label) {
        find(activity, label, View.FIND_VIEWS_WITH_TEXT).performClick();
    }

    @Test public void invalidInputNeverReplacesSavedAddressAndResetOnlyEditsDraft() {
        String original = GameServer.savedAddress(context).toString();
        ServerSettingsActivity activity = open();
        try {
            instrumentation.runOnMainSync(() -> {
                EditText input = address(activity);
                assertEquals(original, input.getText().toString());
                input.setText("8.8.8.8:18085");
                click(activity, R.string.server_save);
                assertNotNull(input.getError());
                click(activity, R.string.server_emulator);
                assertEquals(ServerAddress.EMULATOR, input.getText().toString());
                assertEquals(original, GameServer.savedAddress(context).toString());
            });
        } finally {
            instrumentation.runOnMainSync(activity::finish);
        }
    }

    /** 手动指定已停服的测试地址，检查异步失败提示及重试按钮。 */
    @Test public void unavailableServerShowsRetryWithoutSaving() {
        String target = InstrumentationRegistry.getArguments().getString("offlineServer");
        assumeNotNull(target);
        String original = GameServer.savedAddress(context).toString();
        ServerSettingsActivity activity = open();
        try {
            Button[] check = new Button[1];
            instrumentation.runOnMainSync(() -> {
                address(activity).setText(target);
                check[0] = (Button) find(activity, R.string.check_server, View.FIND_VIEWS_WITH_TEXT);
                check[0].performClick();
            });
            boolean[] ready = {false};
            long deadline = SystemClock.uptimeMillis() + 12000;
            while (!ready[0] && SystemClock.uptimeMillis() < deadline) {
                SystemClock.sleep(100);
                instrumentation.runOnMainSync(() -> ready[0] = check[0].isEnabled());
            }
            instrumentation.runOnMainSync(() -> {
                assertEquals(context.getString(R.string.server_unavailable), check[0].getText().toString());
                assertEquals(original, GameServer.savedAddress(context).toString());
            });
        } finally {
            instrumentation.runOnMainSync(activity::finish);
        }
    }

    /** 仅显式提供临时测试服务器时写入数据。测试结束恢复设备原有配置。 */
    @Test public void savedAddressSupportsHealthUploadAndReadBack() throws Exception {
        String target = InstrumentationRegistry.getArguments().getString("testServer");
        assumeNotNull(target);
        ServerAddress original = GameServer.savedAddress(context);
        ServerSettingsActivity activity = open();
        try {
            instrumentation.runOnMainSync(() -> {
                address(activity).setText(target);
                click(activity, R.string.server_save);
            });
            assertEquals(target, GameServer.savedAddress(context).toString());
            BlockingQueue<Boolean> results = new LinkedBlockingQueue<>();
            GameServer.configured(context).checkHealth(results::add);
            assertEquals("health", Boolean.TRUE, results.poll(12, TimeUnit.SECONDS));
            String player = "测试" + System.currentTimeMillis() % 1000000;
            GameServer.configured(context).uploadScore(player, Difficulty.NORMAL, 120, 61,
                    () -> results.add(true), () -> results.add(false));
            assertEquals("upload", Boolean.TRUE, results.poll(12, TimeUnit.SECONDS));
            GameServer.configured(context).loadScores(Difficulty.NORMAL,
                    rows -> results.add(rows.stream().anyMatch(row -> player.equals(row.player())
                            && row.score() == 120 && row.duration() == 61)), () -> results.add(false));
            assertEquals("read back", Boolean.TRUE, results.poll(12, TimeUnit.SECONDS));
        } finally {
            GameServer.saveAddress(context, original);
            instrumentation.runOnMainSync(activity::finish);
        }
    }
}
