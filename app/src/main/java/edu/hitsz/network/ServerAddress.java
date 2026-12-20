package edu.hitsz.network;

import java.net.InetAddress;
import java.net.UnknownHostException;

import edu.hitsz.network.lan.LanAddresses;

/** 在线榜只接受局域网 IPv4 和端口，所有 HTTP 请求都从这里构造地址。 */
public final class ServerAddress {
    public static final String EMULATOR = "10.0.2.2:18085";
    private final InetAddress address;
    private final int port;

    private ServerAddress(InetAddress address, int port) {
        this.address = address;
        this.port = port;
    }

    /** 按十进制逐段解析，不查询 DNS，也不接受网址、账号、路径或有歧义的前导零。 */
    public static ServerAddress parse(String input) {
        String[] parts = input.trim().split(":", -1);
        if (parts.length != 2 || !parts[1].matches("[1-9][0-9]{0,4}")) {
            throw new IllegalArgumentException("请填写 IPv4:端口");
        }
        int port = Integer.parseInt(parts[1]);
        String[] fields = parts[0].split("\\.", -1);
        if (fields.length != 4 || port > 65535) {
            throw new IllegalArgumentException("地址或端口超出范围");
        }
        byte[] bytes = new byte[4];
        for (int i = 0; i < fields.length; i++) {
            if (!fields[i].matches("0|[1-9][0-9]{0,2}") || Integer.parseInt(fields[i]) > 255) {
                throw new IllegalArgumentException("IPv4 地址无效");
            }
            bytes[i] = (byte) Integer.parseInt(fields[i]);
        }
        try {
            InetAddress address = InetAddress.getByAddress(bytes);
            if (!LanAddresses.isLanAddress(address)) {
                throw new IllegalArgumentException("仅支持局域网地址");
            }
            return new ServerAddress(address, port);
        } catch (UnknownHostException impossible) {
            throw new AssertionError(impossible);
        }
    }

    InetAddress address() {
        return address;
    }

    @Override public String toString() {
        return address.getHostAddress() + ":" + port;
    }
}
