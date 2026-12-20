package edu.hitsz.application;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.text.InputFilter;
import android.view.Gravity;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;

import org.json.JSONException;

import java.io.IOException;
import java.net.Inet4Address;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

import edu.hitsz.aircraftwar.R;
import edu.hitsz.network.lan.BattleSession;
import edu.hitsz.network.lan.LanAddresses;
import edu.hitsz.network.lan.LanDiscovery;
import edu.hitsz.network.lan.LanRoom;

import static edu.hitsz.application.AircraftWarActivity.ACCENT;
import static edu.hitsz.application.AircraftWarActivity.FOREGROUND;
import static edu.hitsz.application.AircraftWarActivity.MATCH;
import static edu.hitsz.application.AircraftWarActivity.SECONDARY_TEXT;

/** 观战和对战共用的房主页面。后台线程负责开房和关闭，仅观战模式发布画面。 */
final class HostRoom {
    private static final Object FRAME = new Object();
    private final AircraftWarActivity owner;
    private final Difficulty difficulty;
    private final Runnable start;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Handler worker;
    private final SharedPreferences settings;
    private LanDiscovery discovery;
    private LanRoom room;
    private BattleSession battle;
    private Button startButton;
    private int durationSeconds = 120;
    private boolean ready;
    private TextView status;
    private String name;
    private String address;
    private int viewers;
    private BaseGame gameView;
    private volatile boolean closed;

    HostRoom(AircraftWarActivity owner, Difficulty difficulty, Runnable start) {
        this.owner = owner;
        this.difficulty = difficulty;
        this.start = start;
        settings = owner.getSharedPreferences("settings", Context.MODE_PRIVATE);
        HandlerThread thread = new HandlerThread("AircraftWar-Host");
        thread.start();
        worker = new Handler(thread.getLooper());
    }

    void open() {
        open(null, null);
    }

    /** 观战与对战共用房间命名、动态端口、热点地址和服务发布。 */
    void open(BattleSession battle, Runnable join) {
        this.battle = battle;
        LinearLayout content = page();
        content.addView(owner.text(owner.getString(R.string.room_name), 16, SECONDARY_TEXT, true),
                owner.block(26));
        EditText input = new EditText(owner);
        input.setSingleLine();
        input.setTextColor(FOREGROUND);
        input.setTextSize(21);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(12)});
        input.setSelectAllOnFocus(true);
        input.setText(settings.getString("lanName", owner.getString(R.string.room_default,
                String.valueOf(ThreadLocalRandom.current().nextInt(1000, 10000)))));
        content.addView(input, owner.block(6));
        int hintId = battle == null ? R.string.room_hint : R.string.battle_hint;
        TextView hint = owner.text(owner.getString(hintId), 16, SECONDARY_TEXT, false);
        content.addView(hint, owner.block(14));
        Button host = owner.button(battle == null ? R.string.room_open : R.string.battle_create, true);
        Button browse = join == null ? null : owner.button(R.string.browser_join_battle, false, join);
        host.setOnClickListener(view -> {
            name = input.getText().toString().trim();
            if (name.isEmpty()) {
                input.setError(owner.getString(R.string.room_name_required));
                return;
            }
            WindowInsetsController controller = owner.getWindow().getInsetsController();
            if (controller != null) {
                controller.hide(WindowInsets.Type.ime());
            }
            settings.edit().putString("lanName", name).apply();
            input.setEnabled(false);
            host.setEnabled(false);
            if (browse != null) {
                browse.setEnabled(false);
            }
            host.setText(R.string.room_connecting);
            worker.post(() -> {
                try {
                    List<Inet4Address> addresses = LanAddresses.ipv4(owner);
                    room = battle == null
                            ? new LanRoom(addresses, name, difficulty,
                                    count -> main.post(() -> updateViewers(count)), null)
                            : LanRoom.forBattle(addresses, name, difficulty, battle);
                    main.post(() -> showLobby(addresses));
                } catch (IOException | SecurityException error) {
                    main.post(() -> {
                        if (!closed) {
                            input.setEnabled(true);
                            host.setEnabled(true);
                            if (browse != null) {
                                browse.setEnabled(true);
                            }
                            host.setText(R.string.room_retry);
                            hint.setText(R.string.room_create_failed);
                        }
                    });
                }
            });
        });
        content.addView(host, owner.block(22));
        if (browse != null) {
            content.addView(browse, owner.block(6));
        }
        content.addView(owner.button(R.string.main_menu, false, owner::finish), owner.block(6));
    }

    private LinearLayout page() {
        LinearLayout content = owner.openPage();
        content.setGravity(Gravity.CENTER_VERTICAL);
        int title = battle == null ? R.string.host_title : R.string.battle_title;
        content.addView(line(owner.getString(title, difficulty.getDisplayName()), 26, FOREGROUND),
                owner.block(0));
        return content;
    }

    private TextView line(String value, int size, int color) {
        TextView text = owner.text(value, size, color, color != SECONDARY_TEXT);
        text.setGravity(Gravity.CENTER);
        return text;
    }

    int durationSeconds() {
        return durationSeconds;
    }

    /** 房主在等待页选择时限，点击开始后通过 BATTLE_START 一次性通知客机。 */
    private void addDurationOptions(LinearLayout content) {
        content.addView(line(owner.getString(R.string.battle_duration), 16, SECONDARY_TEXT),
                owner.block(14));
        RadioGroup options = new RadioGroup(owner);
        options.setOrientation(RadioGroup.HORIZONTAL);
        for (int seconds : new int[]{60, 120, 180}) {
            RadioButton option = new RadioButton(owner);
            option.setId(android.view.View.generateViewId());
            option.setText(owner.getString(R.string.battle_seconds, seconds));
            option.setTextColor(FOREGROUND);
            option.setOnClickListener(view -> durationSeconds = seconds);
            options.addView(option, new RadioGroup.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
            if (seconds == durationSeconds) {
                options.check(option.getId());
            }
        }
        content.addView(options, owner.block(4));
    }

    private void showLobby(List<Inet4Address> addresses) {
        if (closed) {
            return;
        }
        LinearLayout content = page();
        LinearLayout panel = new LinearLayout(owner);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setPadding(owner.dp(12), owner.dp(16), owner.dp(12), owner.dp(16));
        panel.setBackground(owner.panelBackground());
        TextView title = line(name, 26, ACCENT);
        panel.addView(title, owner.block(0));
        status = line("", 16, FOREGROUND);
        panel.addView(status, owner.block(6));
        panel.addView(line(owner.getString(R.string.room_address), 14, SECONDARY_TEXT), owner.block(18));
        for (Inet4Address ip : addresses) {
            String endpoint = ip.getHostAddress() + ":" + room.port();
            if (address == null) {
                address = endpoint;
            }
            TextView value = line(endpoint, 18, FOREGROUND);
            value.setTextIsSelectable(true);
            panel.addView(value, owner.block(4));
        }
        content.addView(panel, owner.block(20));
        int message = battle == null ? R.string.room_public : R.string.battle_public;
        TextView tip = line(owner.getString(message), 15, SECONDARY_TEXT);
        content.addView(tip, owner.block(16));
        startButton = owner.button(battle == null ? R.string.start_game : R.string.battle_start,
                true, start);
        if (battle == null) {
            updateViewers(viewers);
        } else {
            addDurationOptions(content);
            setReady(ready);
        }
        content.addView(startButton, owner.block(20));
        content.addView(owner.button(R.string.main_menu, false, owner::finish), owner.block(6));

        // 即使所在网络禁用组播，也可通过上方的 IP 和端口直连。
        discovery = new LanDiscovery(owner, battle == null
                ? LanDiscovery.Mode.SPECTATE : LanDiscovery.Mode.BATTLE);
        discovery.advertise(name, difficulty, room.port(), registered -> {
            name = registered;
            title.setText(name);
            room.rename(name);
            if (battle == null) {
                updateViewers(viewers);
            }
        }, () -> tip.setText(R.string.room_manual_only));
    }

    void setReady(boolean ready) {
        this.ready = ready;
        if (!closed && startButton != null) {
            startButton.setEnabled(ready);
            status.setText(ready ? R.string.battle_ready : R.string.battle_waiting);
            status.setTextColor(ready ? ACCENT : FOREGROUND);
        }
    }

    void stopAdvertising() {
        if (discovery != null) {
            discovery.close();
            discovery = null;
        }
    }

    void showGame(BaseGame game) {
        gameView = game;
        LinearLayout content = new LinearLayout(owner);
        content.setOrientation(LinearLayout.VERTICAL);
        status = line("", 15, ACCENT);
        status.setPadding(0, owner.dp(5), 0, owner.dp(5));
        updateViewers(viewers);
        content.addView(status, owner.block(0));
        content.addView(game, new LinearLayout.LayoutParams(MATCH, 0, 1));
        owner.present(content);
    }

    private void updateViewers(int count) {
        viewers = count;
        if (!closed && status != null) {
            status.setText(gameView == null ? owner.getString(R.string.room_viewers, count)
                    : owner.getString(R.string.room_live, name, count, address));
        }
    }

    void publish(GameSnapshot frame) {
        if (!closed) {
            worker.removeCallbacksAndMessages(FRAME);
            worker.postDelayed(() -> {
                try {
                    room.publish(frame);
                } catch (JSONException error) {
                    main.post(() -> {
                        if (!closed) {
                            gameView.stopSharing();
                            status.setText(R.string.room_offline);
                            close();
                        }
                    });
                }
            }, FRAME, 0);
        }
    }

    void setPaused(boolean paused) {
        if (!closed) {
            worker.post(() -> room.setPaused(paused));
        }
    }

    void end(int score) {
        finish(() -> room.end(score));
    }

    void close() {
        finish(() -> {
            if (room != null) {
                room.close();
            }
        });
    }

    private void finish(Runnable action) {
        if (!closed) {
            closed = true;
            stopAdvertising();
            // 让最后一帧先于 END 发出。开房时按返回也能等端口绑定完成后关闭它。
            worker.post(action);
            worker.getLooper().quitSafely();
        }
    }
}
