package edu.hitsz.network.lan;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.net.InetAddress;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;

import edu.hitsz.application.Difficulty;
import edu.hitsz.application.GameSnapshot;

/** 每局由房主手机持有一个房间。所有角色共用连接和握手，画面只发给观众。 */
public final class LanRoom implements LanConnection.Listener, AutoCloseable {
    /** 观战与对战独立演进。发现、握手和回包使用同一个角色版本号。 */
    public enum Role {
        SPECTATOR(1), PLAYER(3);

        public final int version;

        Role(int version) {
            this.version = version;
        }
    }

    /**
     * 第二名玩家席位。传 null 时房间只接受观战。
     * 回调按顺序执行，处理器应把业务消息投递到游戏线程，不能阻塞连接。
     */
    public interface BattleHandler {
        void onPlayerJoined(LanConnection player);
        void onPlayerMessage(LanConnection player, JSONObject message);
        void onPlayerLeft();
    }

    private final LanServer server;
    private final Set<InetAddress> interfaces;
    private String name;
    private final Difficulty difficulty;
    private final IntConsumer onViewers;
    private final BattleHandler battle;
    private final boolean battleOnly;
    private final ScheduledThreadPoolExecutor timer = new ScheduledThreadPoolExecutor(1);
    private final Map<LanConnection, ScheduledFuture<?>> pending = new HashMap<>();
    private final Set<LanConnection> viewers = new HashSet<>();
    private LanConnection player;
    private String latest;
    private boolean paused;
    private boolean closed;

    /** 在后台线程打开端口。onViewers 从连接线程通知人数变化。 */
    public LanRoom(List<? extends InetAddress> addresses, String name, Difficulty difficulty,
                   IntConsumer onViewers, BattleHandler battle) throws IOException {
        this(addresses, name, difficulty, onViewers, battle, false);
    }

    /** 对战局只接受一名玩家，不发布画面，也不会让误用直连的观众停在等待页。 */
    public static LanRoom forBattle(List<? extends InetAddress> addresses, String name,
                                    Difficulty difficulty, BattleHandler battle) throws IOException {
        return new LanRoom(addresses, name, difficulty, ignored -> {},
                Objects.requireNonNull(battle), true);
    }

    private LanRoom(List<? extends InetAddress> addresses, String name, Difficulty difficulty,
                    IntConsumer onViewers, BattleHandler battle, boolean battleOnly) throws IOException {
        if (addresses.isEmpty()) {
            throw new IOException("No local network");
        }
        interfaces = new HashSet<>(addresses);
        this.name = name;
        this.difficulty = difficulty;
        this.onViewers = onViewers;
        this.battle = battle;
        this.battleOnly = battleOnly;
        timer.setRemoveOnCancelPolicy(true);
        server = new LanServer(addresses.size() == 1 ? addresses.get(0) : null, this);
    }

    public int port() {
        return server.port();
    }

    /** 重名时 Android 会为服务分配新的显示名。 */
    public synchronized void rename(String name) {
        this.name = name;
    }

    public static String join(Role role) {
        return new JSONObject(Map.of("type", "JOIN", "version", role.version, "role", role.name())).toString();
    }

    @Override
    public synchronized void onOpen(LanConnection peer) {
        InetAddress remote = peer.remoteAddress();
        if (closed || !interfaces.contains(peer.localAddress())
                || !(remote.isSiteLocalAddress() || remote.isLinkLocalAddress()
                || remote.isLoopbackAddress())) {
            peer.close();
            return;
        }
        pending.put(peer, timer.schedule(() -> expire(peer), 5, TimeUnit.SECONDS));
    }

    private synchronized void expire(LanConnection peer) {
        if (pending.remove(peer) != null) {
            peer.close();
        }
    }

    @Override
    public synchronized void onMessage(LanConnection peer, String line) {
        if (closed) {
            return;
        }
        ScheduledFuture<?> handshake = pending.remove(peer);
        try {
            if (handshake != null) {
                handshake.cancel(false);
                admit(peer, new JSONObject(line));
            } else if (peer == player) {
                JSONObject event = new JSONObject(line);
                if (event.getString("type").startsWith("BATTLE_")) {
                    battle.onPlayerMessage(peer, event);
                } else {
                    reject(peer, "FORBIDDEN");
                }
            } else {
                // 即使伪造消息中的 role 也无法把观众升级成玩家。
                reject(peer, "FORBIDDEN");
            }
        } catch (JSONException invalid) {
            reject(peer, "INVALID_MESSAGE");
        }
    }

    private void admit(LanConnection peer, JSONObject request) {
        if (!"JOIN".equals(request.optString("type"))) {
            reject(peer, "INVALID_MESSAGE");
            return;
        }
        String role = request.optString("role");
        if (!Role.PLAYER.name().equals(role) && !Role.SPECTATOR.name().equals(role)) {
            reject(peer, "INVALID_ROLE");
            return;
        }
        Role requested = Role.valueOf(role);
        if (!Integer.valueOf(requested.version).equals(request.opt("version"))) {
            reject(peer, "VERSION_MISMATCH");
            return;
        }
        if (requested == Role.SPECTATOR) {
            if (battleOnly) {
                reject(peer, "BATTLE_ONLY");
                return;
            }
            viewers.add(peer);
            peer.send(welcome(requested));
            if (latest != null) {
                peer.sendFrame(latest);
            }
            onViewers.accept(viewers.size());
        } else if (battle == null) {
            reject(peer, "SPECTATE_ONLY");
        } else if (player != null) {
            reject(peer, "PLAYER_SLOT_TAKEN");
        } else {
            player = peer;
            peer.send(welcome(requested));
            battle.onPlayerJoined(peer);
        }
    }

    private String welcome(Role role) {
        String status = paused ? "PAUSED" : latest == null ? "WAITING" : "LIVE";
        return new JSONObject(Map.of("type", "JOINED", "version", role.version, "role", role.name(),
                "name", name, "difficulty", difficulty.name(), "status", status)).toString();
    }

    private void reject(LanConnection peer, String code) {
        peer.finish(new JSONObject(Map.of("type", "ERROR", "code", code)).toString());
    }

    @Override
    public synchronized void onClosed(LanConnection peer) {
        ScheduledFuture<?> handshake = pending.remove(peer);
        if (handshake != null) {
            handshake.cancel(false);
        }
        if (viewers.remove(peer)) {
            onViewers.accept(viewers.size());
        } else if (player == peer) {
            player = null;
            battle.onPlayerLeft();
        }
    }

    /** 在房主的编码线程调用。每帧只编码一次，晚加入的观众也能立即看到画面。 */
    public void publish(GameSnapshot snapshot) throws JSONException {
        String frame = snapshot.toJson();
        synchronized (this) {
            if (!closed && !paused) {
                latest = frame;
                for (LanConnection viewer : viewers) {
                    viewer.sendFrame(frame);
                }
            }
        }
    }

    public synchronized void setPaused(boolean paused) {
        if (!closed && this.paused != paused) {
            this.paused = paused;
            String line = paused ? "{\"type\":\"PAUSE\"}" : "{\"type\":\"RESUME\"}";
            for (LanConnection viewer : viewers) {
                viewer.send(line);
            }
        }
    }

    public void end(int score) {
        finish(new JSONObject(Map.of("type", "END", "score", score)).toString());
    }

    @Override
    public void close() {
        finish("{\"type\":\"CLOSED\"}");
    }

    private synchronized void finish(String reason) {
        if (!closed) {
            closed = true;
            timer.shutdownNow();
            pending.clear();
            for (LanConnection viewer : viewers) {
                viewer.finish(reason);
            }
            viewers.clear();
            if (player != null) {
                player.finish("{\"type\":\"CLOSED\"}");
            }
            server.close();
        }
    }
}
