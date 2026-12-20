package edu.hitsz.network;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

public class ServerAddressTest {
    @Test public void acceptsEmulatorAndLanEndpoints() {
        for (String target : new String[]{ServerAddress.EMULATOR, "192.168.2.1:65535",
                "172.16.0.1:1", "172.31.255.254:80", "169.254.1.9:9090"}) {
            assertEquals(target, ServerAddress.parse(" " + target + " ").toString());
        }
    }

    @Test public void rejectsPublicAndNonLiteralHosts() {
        for (String host : new String[]{"8.8.8.8", "172.15.0.1", "172.32.0.1", "127.0.0.1",
                "0.0.0.0", "255.255.255.255", "10.0.0.256", "010.0.0.1", "10.1",
                "example.org", "[::1]", "http://10.0.0.1", "10.0.0.1@8.8.8.8"}) {
            assertThrows(host, IllegalArgumentException.class, () -> ServerAddress.parse(host + ":18085"));
        }
    }

    @Test public void rejectsInvalidPortsAndPaths() {
        for (String suffix : new String[]{"", ":", ":0", ":-1", ":65536", ":00080", ":80:81",
                ":80/path", ":80?x", ":80#test", ":99999999999"}) {
            assertThrows(suffix, IllegalArgumentException.class, () -> ServerAddress.parse("10.0.0.1" + suffix));
        }
    }
}
