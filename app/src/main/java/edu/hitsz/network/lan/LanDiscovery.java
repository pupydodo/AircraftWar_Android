package edu.hitsz.network.lan;

import android.annotation.TargetApi;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.nsd.NsdManager;
import android.net.nsd.NsdServiceInfo;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import edu.hitsz.application.Difficulty;

/** 每次开房或进入房间列表使用一个实例。公开方法和界面回调都在主线程执行。 */
public final class LanDiscovery implements AutoCloseable {
    private static final String TYPE = "_aircraftwar._tcp.";
    private static final int RESOLVE_TIMEOUT_MS = 7000;

    /** 发现时可能读不到 TXT，在实例名前缀中区分房间用途，保留原观战房名称。 */
    public enum Mode {
        SPECTATE(LanRoom.Role.SPECTATOR, ""), BATTLE(LanRoom.Role.PLAYER, "B");

        private final String tag;

        private final int version;

        Mode(LanRoom.Role role, String suffix) {
            version = role.version;
            tag = "AW" + version + suffix;
        }

        String prefix(Difficulty difficulty) {
            return tag + "-" + difficulty.name() + "-";
        }

        Room parse(String name, Network network) {
            if (name == null) {
                return null;
            }
            String[] parts = name.split("-", 3);
            if (parts.length != 3 || !tag.equals(parts[0]) || parts[2].trim().isEmpty()) {
                return null;
            }
            try {
                return new Room(parts[2], Difficulty.valueOf(parts[1]), version, network);
            } catch (IllegalArgumentException unknownMode) {
                return null;
            }
        }
    }

    /** 热点下游或 API 33 以下没有可绑定的 Network。 */
    public record Room(String name, Difficulty difficulty, int version, Network network) {}

    private final Mode mode;
    private final NsdManager nsd;
    private final ConnectivityManager connectivity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<Room, NsdServiceInfo> services = new LinkedHashMap<>();
    private NsdManager.RegistrationListener registration;
    private NsdManager.DiscoveryListener browser;
    private Lookup lookup;
    private boolean closed;

    public LanDiscovery(Context context) {
        this(context, Mode.SPECTATE);
    }

    public LanDiscovery(Context context, Mode mode) {
        this.mode = mode;
        Context app = context.getApplicationContext();
        nsd = app.getSystemService(NsdManager.class);
        connectivity = app.getSystemService(ConnectivityManager.class);
    }

    public void advertise(String roomName, Difficulty difficulty, int port,
                          Consumer<String> onRegistered, Runnable onError) {
        if (closed) {
            return;
        }
        stopAdvertising();
        if (nsd == null || port <= 0 || port > 65535) {
            onError.run();
            return;
        }
        String prefix = mode.prefix(difficulty);
        NsdServiceInfo service = new NsdServiceInfo();
        service.setServiceName(prefix + displayName(roomName));
        service.setServiceType(TYPE);
        service.setAttribute("v", String.valueOf(mode.version));
        service.setAttribute("difficulty", difficulty.name());
        service.setPort(port);
        registration = new NsdManager.RegistrationListener() {
            @Override public void onServiceRegistered(NsdServiceInfo info) {
                main.post(() -> {
                    if (registration == this) {
                        // NSD 可能因同名冲突在末尾追加序号。
                        String actual = info.getServiceName();
                        onRegistered.accept(actual.startsWith(prefix) ? actual.substring(prefix.length()) : actual);
                    }
                });
            }

            @Override public void onRegistrationFailed(NsdServiceInfo info, int code) {
                main.post(() -> {
                    if (registration == this) {
                        registration = null;
                        onError.run();
                    }
                });
            }

            @Override public void onUnregistrationFailed(NsdServiceInfo info, int code) {}
            @Override public void onServiceUnregistered(NsdServiceInfo info) {}
        };
        try {
            nsd.registerService(service, NsdManager.PROTOCOL_DNS_SD, registration);
        } catch (IllegalArgumentException | IllegalStateException | SecurityException error) {
            stopAdvertising();
            onError.run();
        }
    }

    private static String displayName(String name) {
        // 给 DNS 标签的 63 字节上限预留前缀和重名后缀，避免截断汉字或 emoji。
        byte[] clean = name.replaceAll("\\p{Cntrl}", "").trim().getBytes(StandardCharsets.UTF_8);
        int end = Math.min(clean.length, 44);
        while (end < clean.length && (clean[end] & 0xc0) == 0x80) {
            end--;
        }
        return end == 0 ? "AircraftWar" : new String(clean, 0, end, StandardCharsets.UTF_8);
    }

    public void browse(Consumer<List<Room>> onRooms, Runnable onError) {
        if (closed) {
            return;
        }
        stopBrowsing();
        if (nsd == null) {
            onError.run();
            return;
        }
        browser = new NsdManager.DiscoveryListener() {
            @Override public void onDiscoveryStarted(String type) {
                main.post(() -> {
                    if (browser == this) {
                        onRooms.accept(new ArrayList<>(services.keySet()));
                    }
                });
            }

            @Override public void onStartDiscoveryFailed(String type, int code) {
                main.post(() -> {
                    if (browser == this) {
                        browser = null;
                        onError.run();
                    }
                });
            }

            @Override public void onServiceFound(NsdServiceInfo info) {
                main.post(() -> update(info, true));
            }

            @Override public void onServiceLost(NsdServiceInfo info) {
                main.post(() -> update(info, false));
            }

            private void update(NsdServiceInfo info, boolean found) {
                if (browser != this) {
                    return;
                }
                Network network = Build.VERSION.SDK_INT >= 33 ? info.getNetwork() : null;
                Room room = mode.parse(info.getServiceName(), network);
                if (room == null || (found && !localNetwork(room.network()))) {
                    return;
                }
                boolean changed = found ? services.put(room, info) == null : services.remove(room) != null;
                if (!found && lookup != null && room.equals(lookup.room)) {
                    lookup.run();
                }
                if (changed && browser == this) {
                    onRooms.accept(new ArrayList<>(services.keySet()));
                }
            }

            @Override public void onStopDiscoveryFailed(String type, int code) {}
            @Override public void onDiscoveryStopped(String type) {}
        };
        try {
            // 不限定默认网络，保留系统返回的原始记录，解析时沿用发现它的接口。
            nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, browser);
        } catch (IllegalArgumentException | IllegalStateException | SecurityException error) {
            stopBrowsing();
            onError.run();
        }
    }

    private boolean localNetwork(Network network) {
        if (network == null || connectivity == null) {
            return true;
        }
        try {
            return LanAddresses.isLocalTransport(connectivity.getNetworkCapabilities(network));
        } catch (SecurityException missingPermission) {
            return false;
        }
    }

    /** 只解析被点击的房间。重试时前一次解析即使晚到也不会更新界面。 */
    @SuppressWarnings("deprecation")
    public void resolve(Room room, BiConsumer<InetAddress, Integer> onResolved, Runnable onError) {
        if (closed) {
            return;
        }
        stopLookup();
        NsdServiceInfo info = services.get(room);
        if (info == null) {
            onError.run();
            return;
        }
        lookup = new Lookup(room, onResolved, onError);
        main.postDelayed(lookup, RESOLVE_TIMEOUT_MS);
        try {
            if (Build.VERSION.SDK_INT >= 34) {
                lookup.unregister = Api34.observe(nsd, main, info, lookup);
            } else {
                // 旧版仅支持一次性解析，没有取消接口。
                nsd.resolveService(info, lookup);
            }
        } catch (IllegalArgumentException | IllegalStateException | SecurityException error) {
            lookup.run();
        }
    }

    private final class Lookup implements NsdManager.ResolveListener, Runnable {
        private final Room room;
        private BiConsumer<InetAddress, Integer> onResolved;
        private Runnable onError;
        private Runnable unregister;

        Lookup(Room room, BiConsumer<InetAddress, Integer> onResolved, Runnable onError) {
            this.room = room;
            this.onResolved = onResolved;
            this.onError = onError;
        }

        @Override public void onResolveFailed(NsdServiceInfo info, int code) {
            main.post(this);
        }

        @Override
        @SuppressWarnings("deprecation")
        public void onServiceResolved(NsdServiceInfo info) {
            main.post(() -> resolved(info, info.getHost()));
        }

        void resolved(NsdServiceInfo info, InetAddress ip) {
            if (lookup != this) {
                return;
            }
            int port = info.getPort();
            if (!LanAddresses.isLanAddress(ip) || port < 1 || port > 65535
                    || !room.difficulty().name().equals(attribute(info, "difficulty"))
                    || !String.valueOf(room.version()).equals(attribute(info, "v"))) {
                run();
                return;
            }
            var callback = onResolved;
            stopLookup();
            callback.accept(ip, port);
        }

        @Override public void run() {
            if (lookup == this) {
                Runnable callback = onError;
                stopLookup();
                callback.run();
            }
        }
    }

    private static String attribute(NsdServiceInfo info, String key) {
        byte[] value = info.getAttributes().get(key);
        return value == null ? "" : new String(value, StandardCharsets.UTF_8);
    }

    @TargetApi(34)
    private static final class Api34 {
        static Runnable observe(NsdManager nsd, Handler main, NsdServiceInfo info, Lookup lookup) {
            var callback = new NsdManager.ServiceInfoCallback() {
                @Override public void onServiceUpdated(NsdServiceInfo update) {
                    // TXT、端口、IPv4 可能分批到达，等到记录完整后再尝试连接。
                    if (update.getPort() == 0 || update.getAttributes().get("v") == null
                            || update.getAttributes().get("difficulty") == null) {
                        return;
                    }
                    for (InetAddress ip : update.getHostAddresses()) {
                        if (LanAddresses.isLanAddress(ip)) {
                            lookup.resolved(update, ip);
                            return;
                        }
                    }
                }
                @Override public void onServiceInfoCallbackRegistrationFailed(int code) { lookup.run(); }
                @Override public void onServiceLost() { lookup.run(); }
                @Override public void onServiceInfoCallbackUnregistered() {}
            };
            nsd.registerServiceInfoCallback(info, main::post, callback);
            return () -> nsd.unregisterServiceInfoCallback(callback);
        }
    }

    private void stopLookup() {
        if (lookup != null) {
            Lookup old = lookup;
            lookup = null;
            main.removeCallbacks(old);
            old.onResolved = null;
            old.onError = null;
            if (old.unregister != null) {
                unregister(old.unregister);
            }
        }
    }

    private void stopBrowsing() {
        stopLookup();
        services.clear();
        if (browser != null) {
            var old = browser;
            browser = null;
            unregister(() -> nsd.stopServiceDiscovery(old));
        }
    }

    private void stopAdvertising() {
        if (registration != null) {
            var old = registration;
            registration = null;
            unregister(() -> nsd.unregisterService(old));
        }
    }

    private static void unregister(Runnable stop) {
        try {
            stop.run();
        } catch (IllegalArgumentException | IllegalStateException | SecurityException ignored) {
            // NSD 可能已在异步失败时移除监听器，旧平台重复注销会抛异常。
        }
    }

    @Override public void close() {
        closed = true;
        stopBrowsing();
        stopAdvertising();
        main.removeCallbacksAndMessages(null);
    }
}
