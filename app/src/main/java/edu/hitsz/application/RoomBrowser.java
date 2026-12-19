package edu.hitsz.application;

import android.net.Network;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.network.lan.LanAddresses;
import edu.hitsz.network.lan.LanDiscovery;

import static edu.hitsz.application.AircraftWarActivity.ACCENT;
import static edu.hitsz.application.AircraftWarActivity.FOREGROUND;
import static edu.hitsz.application.AircraftWarActivity.SECONDARY_TEXT;
import static edu.hitsz.application.AircraftWarActivity.WRAP;

/** 观战和对战共用找房页，按用途搜索，解析完成后由调用方建立对应身份的连接。 */
final class RoomBrowser {
    @FunctionalInterface
    interface OnJoin {
        void connect(InetAddress ip, int port, Network network);
    }

    private final AircraftWarActivity owner;
    private final LanDiscovery.Mode mode;
    private final OnJoin onJoin;
    private final List<Button> joinButtons = new ArrayList<>();
    private LanDiscovery discovery;
    private LinearLayout rooms;
    private TextView searchStatus;
    private Button refresh;
    private EditText input;
    private TextView error;
    private Button enter;
    private String endpoint;

    RoomBrowser(AircraftWarActivity owner, LanDiscovery.Mode mode, OnJoin onJoin) {
        this.owner = owner;
        this.mode = mode;
        this.onJoin = onJoin;
    }

    void show(String address) {
        stop();
        endpoint = null;
        LinearLayout form = owner.openPage();
        owner.addHeading(form, mode == LanDiscovery.Mode.BATTLE
                ? R.string.browser_join_battle : R.string.join_room, 30);
        form.addView(owner.text(owner.getString(R.string.search_hint), 15, SECONDARY_TEXT, false),
                owner.block(8));
        LinearLayout row = new LinearLayout(owner);
        row.setGravity(Gravity.CENTER_VERTICAL);
        searchStatus = owner.text("", 16, ACCENT, true);
        row.addView(searchStatus, new LinearLayout.LayoutParams(0, WRAP, 1));
        refresh = owner.button(R.string.refresh_rooms, false, this::start);
        row.addView(refresh, new LinearLayout.LayoutParams(WRAP, WRAP));
        form.addView(row, owner.block(18));
        rooms = new LinearLayout(owner);
        rooms.setOrientation(LinearLayout.VERTICAL);
        form.addView(rooms, owner.block(0));

        form.addView(owner.text(owner.getString(R.string.room_address), 16, SECONDARY_TEXT, true),
                owner.block(24));
        input = new EditText(owner);
        input.setHint(R.string.room_join_hint);
        input.setTextColor(FOREGROUND);
        input.setHintTextColor(SECONDARY_TEXT);
        input.setTextSize(19);
        input.setSingleLine();
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(32)});
        input.setImeOptions(EditorInfo.IME_ACTION_DONE);
        input.setOnEditorActionListener((view, action, event) -> {
            if (action != EditorInfo.IME_ACTION_DONE) {
                return false;
            }
            joinDirect();
            return true;
        });
        input.setText(address);
        input.setSelection(input.length());
        form.addView(input, owner.block(4));
        error = owner.text("", 16, SECONDARY_TEXT, false);
        error.setVisibility(View.GONE);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        form.addView(error, owner.block(8));
        enter = owner.button(R.string.room_enter, true, this::joinDirect);
        form.addView(enter, owner.block(12));
        form.addView(owner.button(R.string.main_menu, false, owner::finish), owner.block(6));
    }

    /** 页面在前台时开始搜索，重复调用即刷新。 */
    void start() {
        stop();
        endpoint = null;
        searchStatus.setText(R.string.room_search);
        discovery = new LanDiscovery(owner, mode);
        discovery.browse(this::showRooms, () -> searchStatus.setText(R.string.room_search_failed));
    }

    void stop() {
        if (discovery != null) {
            discovery.close();
            discovery = null;
            joinButtons.clear();
            rooms.removeAllViews();
            setBusy(false);
        }
    }

    /** 自动发现的房间也保存实际地址，方便断线后直接重连。 */
    String address() {
        if (endpoint != null) {
            return endpoint;
        }
        return input == null ? "" : input.getText().toString();
    }

    private void showRooms(List<LanDiscovery.Room> available) {
        joinButtons.clear();
        rooms.removeAllViews();
        searchStatus.setText(available.isEmpty() ? owner.getString(R.string.room_search)
                : owner.getString(R.string.room_count, available.size()));
        for (var room : available) {
            LinearLayout row = new LinearLayout(owner);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(owner.dp(14), owner.dp(8), owner.dp(8), owner.dp(8));
            row.setBackground(owner.panelBackground());
            LinearLayout labels = new LinearLayout(owner);
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.addView(owner.text(room.name(), 18, FOREGROUND, true), owner.block(0));
            labels.addView(owner.text(owner.getString(R.string.room_mode, room.difficulty().getDisplayName()),
                    14, SECONDARY_TEXT, false), owner.block(2));
            row.addView(labels, new LinearLayout.LayoutParams(0, WRAP, 1));
            Button join = owner.button(R.string.room_watch, true, () -> {
                if (discovery == null || !enter.isEnabled()) {
                    return;
                }
                setBusy(true);
                discovery.resolve(room, (ip, port) -> connect(ip, port, room.network()),
                        () -> showError(R.string.room_resolve_failed));
            });
            join.setEnabled(enter.isEnabled());
            joinButtons.add(join);
            row.addView(join, new LinearLayout.LayoutParams(WRAP, WRAP));
            rooms.addView(row, owner.block(8));
        }
    }

    private void setBusy(boolean busy) {
        input.setError(null);
        input.setEnabled(!busy);
        refresh.setEnabled(!busy);
        enter.setEnabled(!busy);
        enter.setText(busy ? R.string.room_joining : R.string.room_enter);
        error.setVisibility(View.GONE);
        for (Button join : joinButtons) {
            join.setEnabled(!busy);
        }
    }

    void joinDirect() {
        if (discovery == null || !enter.isEnabled()) {
            return;
        }
        String[] parts = input.getText().toString().trim().split(":", -1);
        int port = parts.length == 2 && parts[1].matches("[0-9]{1,5}") ? Integer.parseInt(parts[1]) : 0;
        InetAddress ip = null;
        if (port > 0 && port <= 65535) {
            try {
                ip = LanAddresses.parse(parts[0]);
            } catch (IllegalArgumentException invalid) {
                // 统一在输入框提示地址格式错误。
            }
        }
        if (ip == null) {
            input.requestFocus();
            input.setError(owner.getString(R.string.room_invalid));
            return;
        }
        connect(ip, port, null);
    }

    private void connect(InetAddress ip, int port, Network network) {
        WindowInsetsController controller = owner.getWindow().getInsetsController();
        if (controller != null) {
            controller.hide(WindowInsets.Type.ime());
        }
        setBusy(true);
        endpoint = ip.getHostAddress() + ":" + port;
        Network route = network != null ? network : LanAddresses.networkFor(owner, ip);
        onJoin.connect(ip, port, route);
    }

    void showError(int message) {
        endpoint = null;
        setBusy(false);
        error.setText(message);
        error.setVisibility(View.VISIBLE);
    }
}
