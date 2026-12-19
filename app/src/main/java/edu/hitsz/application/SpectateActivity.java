package edu.hitsz.application;

import android.net.Network;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.net.InetAddress;
import java.util.ArrayList;
import java.util.List;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.network.SpectateClient;
import edu.hitsz.network.lan.LanAddresses;
import edu.hitsz.network.lan.LanDiscovery;

/** 房间发现与只读观战。只在房间列表可见时搜索，不启动本地游戏。 */
public final class SpectateActivity extends AircraftWarActivity implements SpectateClient.Listener {
    private LanDiscovery discovery;
    private SpectateClient client;
    private LinearLayout rooms;
    private final List<Button> joinButtons = new ArrayList<>();
    private TextView searchStatus;
    private Button refresh;
    private EditText input;
    private TextView error;
    private Button enter;
    private SpectateView screen;
    private TextView overlay;
    private Button next;
    private boolean paused;
    private boolean hasFrame;
    private String endpoint = "";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (state != null) {
            endpoint = state.getString("address", "");
        }
        showEntry();
    }

    private void showEntry() {
        screen = null;
        overlay = null;
        next = null;
        LinearLayout form = openPage();
        addHeading(form, R.string.join_room, 30);
        form.addView(text(getString(R.string.search_hint), 15, SECONDARY_TEXT, false), block(8));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        searchStatus = text("", 16, ACCENT, true);
        row.addView(searchStatus, new LinearLayout.LayoutParams(0, WRAP, 1));
        refresh = button(R.string.refresh_rooms, false, this::browse);
        row.addView(refresh, new LinearLayout.LayoutParams(WRAP, WRAP));
        form.addView(row, block(18));
        rooms = new LinearLayout(this);
        rooms.setOrientation(LinearLayout.VERTICAL);
        form.addView(rooms, block(0));

        form.addView(text(getString(R.string.room_address), 16, SECONDARY_TEXT, true), block(24));
        input = new EditText(this);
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
        input.setText(endpoint);
        input.setSelection(input.length());
        form.addView(input, block(4));
        error = text("", 16, SECONDARY_TEXT, false);
        error.setVisibility(View.GONE);
        error.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        form.addView(error, block(8));
        enter = button(R.string.room_enter, true, this::joinDirect);
        form.addView(enter, block(12));
        form.addView(button(R.string.main_menu, false, this::finish), block(6));
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (screen == null) {
            browse();
        }
    }

    private void browse() {
        stopBrowsing();
        joinButtons.clear();
        rooms.removeAllViews();
        input.setError(null);
        error.setVisibility(View.GONE);
        searchStatus.setText(R.string.room_search);
        discovery = new LanDiscovery(this);
        discovery.browse(this::showRooms, () -> searchStatus.setText(R.string.room_search_failed));
    }

    private void showRooms(List<LanDiscovery.Room> available) {
        joinButtons.clear();
        rooms.removeAllViews();
        searchStatus.setText(available.isEmpty() ? getString(R.string.room_search)
                : getString(R.string.room_count, available.size()));
        for (var room : available) {
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(14), dp(8), dp(8), dp(8));
            row.setBackground(panelBackground());
            LinearLayout labels = new LinearLayout(this);
            labels.setOrientation(LinearLayout.VERTICAL);
            labels.addView(text(room.name(), 18, FOREGROUND, true), block(0));
            labels.addView(text(getString(R.string.room_mode, room.difficulty().getDisplayName()),
                    14, SECONDARY_TEXT, false), block(2));
            row.addView(labels, new LinearLayout.LayoutParams(0, WRAP, 1));
            Button join = button(R.string.room_watch, true, () -> {
                setBusy(true);
                discovery.resolve(room, (ip, port) -> connect(ip, port, room.network()),
                        () -> showError(R.string.room_resolve_failed));
            });
            join.setEnabled(enter.isEnabled());
            joinButtons.add(join);
            row.addView(join, new LinearLayout.LayoutParams(WRAP, WRAP));
            rooms.addView(row, block(8));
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

    private void joinDirect() {
        if (!enter.isEnabled()) {
            return;
        }
        String[] parts = input.getText().toString().trim().split(":", -1);
        if (parts.length == 2 && parts[1].matches("[0-9]{1,5}")) {
            int port = Integer.parseInt(parts[1]);
            if (port > 0 && port <= 65535) {
                try {
                    connect(LanAddresses.parse(parts[0]), port, null);
                    return;
                } catch (IllegalArgumentException invalid) {
                    // 输入必须是局域网 IPv4 字面地址。
                }
            }
        }
        input.requestFocus();
        input.setError(getString(R.string.room_invalid));
    }

    private void connect(InetAddress ip, int port, Network network) {
        WindowInsetsController controller = getWindow().getInsetsController();
        if (controller != null) {
            controller.hide(WindowInsets.Type.ime());
        }
        setBusy(true);
        endpoint = ip.getHostAddress() + ":" + port;
        Network route = network != null ? network : LanAddresses.networkFor(this, ip);
        client = new SpectateClient(ip, port, route, this);
    }

    private void showError(int message) {
        setBusy(false);
        error.setText(message);
        error.setVisibility(View.VISIBLE);
    }

    private void stopBrowsing() {
        if (discovery != null) {
            discovery.close();
            discovery = null;
        }
    }

    @Override
    protected void onStop() {
        stopBrowsing();
        if (screen == null) {
            if (client != null) {
                client.close();
                client = null;
            }
            setBusy(false);
        }
        super.onStop();
    }

    @Override
    public void onReady(String name, Difficulty difficulty, boolean isPaused) {
        stopBrowsing();
        joinButtons.clear();
        rooms.removeAllViews();
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        TextView heading = text(getString(R.string.spectate_title, difficulty.getDisplayName(), name),
                16, ACCENT, true);
        heading.setGravity(Gravity.CENTER);
        heading.setPadding(0, dp(8), 0, dp(8));
        content.addView(heading, block(0));
        FrameLayout area = new FrameLayout(this);
        screen = new SpectateView(this, difficulty);
        area.addView(screen, new FrameLayout.LayoutParams(MATCH, MATCH));
        overlay = text("", 19, FOREGROUND, true);
        overlay.setBackground(panelBackground());
        overlay.setGravity(Gravity.CENTER);
        overlay.setPadding(dp(24), dp(16), dp(24), dp(16));
        overlay.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        area.addView(overlay, new FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER));
        content.addView(area, new LinearLayout.LayoutParams(MATCH, 0, 1));
        next = button(R.string.spectate_again, true);
        next.setVisibility(View.GONE);
        content.addView(next, block(6));
        content.addView(button(R.string.spectate_exit, false, this::finish), block(6));
        present(content);
        hasFrame = false;
        onPaused(isPaused);
    }

    @Override
    public void onFrame(GameSnapshot frame) {
        screen.showFrame(frame);
        hasFrame = true;
        if (!paused) {
            overlay.setVisibility(View.GONE);
        }
    }

    @Override
    public void onPaused(boolean paused) {
        this.paused = paused;
        overlay.setText(paused ? R.string.spectate_paused : R.string.spectate_waiting);
        overlay.setVisibility(paused || !hasFrame ? View.VISIBLE : View.GONE);
    }

    @Override
    public void onEnd(int score) {
        stopped(getString(R.string.spectate_end, score), false);
    }

    @Override
    public void onHostLeft() {
        stopped(getString(R.string.spectate_closed), false);
    }

    @Override
    public void onError(String code) {
        if (screen != null) {
            stopped(getString(R.string.spectate_lost), true);
        } else {
            showError("VERSION_MISMATCH".equals(code) ? R.string.room_wrong_version : R.string.room_join_failed);
        }
    }

    private void stopped(String message, boolean retry) {
        overlay.setText(message);
        overlay.setVisibility(View.VISIBLE);
        next.setText(retry ? R.string.spectate_retry : R.string.spectate_again);
        next.setVisibility(View.VISIBLE);
        next.setOnClickListener(view -> {
            if (!retry) {
                endpoint = "";
            }
            showEntry();
            browse();
            if (retry) {
                joinDirect();
            }
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("address", screen == null ? input.getText().toString() : endpoint);
    }

    @Override
    protected void onDestroy() {
        stopBrowsing();
        if (client != null) {
            client.close();
        }
        super.onDestroy();
    }
}
