package edu.hitsz.network.lan;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.InetAddresses;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.RouteInfo;
import android.os.Build;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 只连接私有或链路本地 IPv4，手动加入时不查询 DNS。 */
public final class LanAddresses {
    private LanAddresses() {}

    public static boolean isLanAddress(InetAddress address) {
        return address instanceof Inet4Address
                && (address.isSiteLocalAddress() || address.isLinkLocalAddress());
    }

    public static Inet4Address parse(String literal) {
        if (literal != null && literal.matches("[0-9]{1,3}(\\.[0-9]{1,3}){3}")) {
            InetAddress address = InetAddresses.parseNumericAddress(literal);
            if (isLanAddress(address)) {
                return (Inet4Address) address;
            }
        }
        throw new IllegalArgumentException("请输入局域网 IPv4 地址");
    }

    public static List<Inet4Address> ipv4(Context context) {
        Set<Inet4Address> addresses = new LinkedHashSet<>();
        Set<String> known = new HashSet<>();
        for (LinkProperties link : localNetworks(context, known).values()) {
            for (LinkAddress local : link.getLinkAddresses()) {
                if (isLanAddress(local.getAddress())) {
                    addresses.add((Inet4Address) local.getAddress());
                }
            }
        }
        // 热点下游接口在部分设备上没有 Android Network。只补充常见局域网接口，
        // 避免把蜂窝网络或 VPN 也使用的 10.x.x.x 地址展示给观众。
        try {
            Enumeration<NetworkInterface> all = NetworkInterface.getNetworkInterfaces();
            while (all != null && all.hasMoreElements()) {
                NetworkInterface nic = all.nextElement();
                String name = nic.getName();
                if (known.contains(name) || !name.matches("(wlan|swlan|ap|softap|wifi|eth|br|rndis).*")) {
                    continue;
                }
                Enumeration<InetAddress> ips = nic.getInetAddresses();
                while (ips.hasMoreElements()) {
                    InetAddress ip = ips.nextElement();
                    if (isLanAddress(ip)) {
                        addresses.add((Inet4Address) ip);
                    }
                }
            }
        } catch (SocketException | SecurityException | NullPointerException ignored) {
            // Android 11 的虚拟接口缺失父接口时，getNetworkInterfaces 可能抛空指针异常。
        }
        return new ArrayList<>(addresses);
    }

    /** 让无互联网的 Wi-Fi 也能直连房主，不依赖系统默认网络。热点接口可能返回 null。 */
    public static Network networkFor(Context context, InetAddress address) {
        if (!isLanAddress(address)) {
            return null;
        }
        for (var entry : localNetworks(context, new HashSet<>()).entrySet()) {
            for (RouteInfo route : entry.getValue().getRoutes()) {
                if (Build.VERSION.SDK_INT >= 33 && route.getType() != RouteInfo.RTN_UNICAST) {
                    continue;
                }
                if (!route.isDefaultRoute() && !route.hasGateway() && route.matches(address)) {
                    return entry.getKey();
                }
            }
        }
        return null;
    }

    // 只在开房展示地址、手动加入时取一次快照，无需常驻网络监听器。
    @SuppressWarnings("deprecation")
    private static Map<Network, LinkProperties> localNetworks(Context context, Set<String> known) {
        Map<Network, LinkProperties> result = new LinkedHashMap<>();
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        if (manager != null) {
            try {
                for (Network network : manager.getAllNetworks()) {
                    LinkProperties link = manager.getLinkProperties(network);
                    if (link != null) {
                        known.add(link.getInterfaceName());
                        if (isLocalTransport(manager.getNetworkCapabilities(network))) {
                            result.put(network, link);
                        }
                    }
                }
            } catch (SecurityException ignored) {
                // 仍可尝试热点接口或按系统路由直连。
            }
        }
        return result;
    }

    static boolean isLocalTransport(NetworkCapabilities caps) {
        return caps != null && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
                && !caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
    }
}
