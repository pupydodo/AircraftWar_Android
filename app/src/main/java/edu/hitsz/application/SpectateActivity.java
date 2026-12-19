package edu.hitsz.application;

import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.network.SpectateClient;
import edu.hitsz.network.lan.LanDiscovery;

/** 房间发现与只读观战。只在房间列表可见时搜索，不启动本地游戏。 */
public final class SpectateActivity extends AircraftWarActivity implements SpectateClient.Listener {
    private RoomBrowser browser;
    private SpectateClient client;
    private SpectateView screen;
    private TextView overlay;
    private Button next;
    private boolean paused;
    private boolean hasFrame;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        browser = new RoomBrowser(this, LanDiscovery.Mode.SPECTATE,
                (ip, port, route) -> client = new SpectateClient(ip, port, route, this));
        browser.show(state == null ? "" : state.getString("address", ""));
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (screen == null) {
            browser.start();
        }
    }

    @Override
    protected void onStop() {
        browser.stop();
        if (screen == null && client != null) {
            client.close();
            client = null;
        }
        super.onStop();
    }

    @Override
    public void onReady(String name, Difficulty difficulty, boolean isPaused) {
        browser.stop();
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
            browser.showError(switch (code) {
                case "VERSION_MISMATCH" -> R.string.room_wrong_version;
                case "BATTLE_ONLY" -> R.string.browser_battle_only;
                default -> R.string.room_join_failed;
            });
        }
    }

    private void stopped(String message, boolean retry) {
        overlay.setText(message);
        overlay.setVisibility(View.VISIBLE);
        next.setText(retry ? R.string.spectate_retry : R.string.spectate_again);
        next.setVisibility(View.VISIBLE);
        next.setOnClickListener(view -> {
            screen = null;
            overlay = null;
            next = null;
            browser.show(retry ? browser.address() : "");
            browser.start();
            if (retry) {
                browser.joinDirect();
            }
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString("address", browser.address());
    }

    @Override
    protected void onDestroy() {
        browser.stop();
        if (client != null) {
            client.close();
        }
        super.onDestroy();
    }
}
