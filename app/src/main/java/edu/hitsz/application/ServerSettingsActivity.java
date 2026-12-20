package edu.hitsz.application;

import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.network.GameServer;
import edu.hitsz.network.ServerAddress;
import okhttp3.Call;

/** 在线榜设置只影响本机 HTTP 请求，观战和双人对战仍使用各自的房间地址。 */
public final class ServerSettingsActivity extends AircraftWarActivity {
    private EditText input;
    private Button check;
    private Call pending;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout page = openPage();
        page.setGravity(Gravity.CENTER_VERTICAL);
        addHeading(page, R.string.server_settings, 28);
        page.addView(text(getString(R.string.server_hint), 16, SECONDARY_TEXT, false), block(18));
        input = new EditText(this);
        input.setSingleLine();
        input.setTextColor(FOREGROUND);
        input.setTextSize(20);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setSelectAllOnFocus(true);
        input.setContentDescription(getString(R.string.server_address));
        input.setText(state == null ? GameServer.savedAddress(this).toString() : state.getString("draft"));
        page.addView(input, block(12));
        check = button(R.string.check_server, false, this::testAddress);
        page.addView(check, block(16));
        page.addView(button(R.string.server_save, true, this::save), block(8));
        page.addView(button(R.string.server_emulator, false,
                () -> input.setText(ServerAddress.EMULATOR)), block(8));
        page.addView(button(R.string.main_menu, false, this::finish), block(8));
        input.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable value) {
                // 修改地址后，上一台服务器的迟到响应不能覆盖当前测试状态。
                cancelTest();
                check.setText(R.string.check_server);
            }
        });
    }

    private ServerAddress readAddress() {
        try {
            return ServerAddress.parse(input.getText().toString());
        } catch (IllegalArgumentException invalid) {
            input.setError(getString(R.string.server_invalid));
            input.requestFocus();
            return null;
        }
    }

    /** 只测试输入框内的地址，检查失败或拒绝授权都不覆盖之前保存的设置。 */
    private void testAddress() {
        ServerAddress target = readAddress();
        if (target == null) {
            return;
        }
        withServerPermission(() -> {
            check.setEnabled(false);
            check.setText(R.string.checking_server);
            pending = new GameServer(this, target).checkHealth(healthy -> {
                pending = null;
                check.setEnabled(true);
                check.setText(healthy ? R.string.server_ok : R.string.server_unavailable);
            });
        }, () -> check.setText(R.string.server_permission_denied));
    }

    private void save() {
        ServerAddress target = readAddress();
        if (target != null) {
            GameServer.saveAddress(this, target);
            Toast.makeText(this, R.string.server_saved, Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    private void cancelTest() {
        if (pending != null) {
            pending.cancel();
            pending = null;
            check.setEnabled(true);
        }
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("draft", input.getText().toString());
    }

    @Override protected void onDestroy() {
        cancelTest();
        super.onDestroy();
    }
}
