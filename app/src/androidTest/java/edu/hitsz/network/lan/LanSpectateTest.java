package edu.hitsz.network.lan;

import android.os.Looper;

import org.junit.Test;

import java.net.InetAddress;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import edu.hitsz.application.Difficulty;
import edu.hitsz.application.GameSnapshot;
import edu.hitsz.application.Sprite;
import edu.hitsz.network.SpectateClient;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

/** 在设备上跑完整的 TCP 握手、Android JSON 解码和主线程交付，不依赖外部服务。 */
public class LanSpectateTest {
    private static final InetAddress LOCAL = InetAddress.getLoopbackAddress();

    @Test
    public void directConnectionOnlyAcceptsLocalIpv4Literals() {
        for (String valid : List.of("10.0.2.16", "172.31.1.1", "192.168.43.1", "169.254.1.2")) {
            assertEquals(valid, LanAddresses.parse(valid).getHostAddress());
        }
        for (String invalid : List.of("localhost", "8.8.8.8", "127.0.0.1", "172.32.0.1",
                "10.1", "192.168.0.256", "224.0.0.1", "::1")) {
            assertThrows(IllegalArgumentException.class, () -> LanAddresses.parse(invalid));
        }
    }

    @Test
    public void lateViewerGetsPausedFrameAndEndBeforeSocketClose() throws Exception {
        Events events = new Events();
        try (LanRoom host = new LanRoom(List.of(LOCAL), "一号", Difficulty.NORMAL, n -> {}, null)) {
            GameSnapshot initial = frame(7, 230);
            host.publish(initial);
            host.setPaused(true);
            try (SpectateClient viewer = new SpectateClient(LOCAL, host.port(), null, events)) {
                events.expect("一号:NORMAL:true");
                events.expect(initial);
                host.setPaused(false);
                events.expect("RESUME");
                GameSnapshot last = frame(9, 0);
                host.publish(last);
                host.end(last.score());
                events.expect(last);
                events.expect("END:200");
            }
        }
    }

    @Test
    public void leavingTheLobbyIsNotAGameResult() throws Exception {
        Events events = new Events();
        try (LanRoom host = new LanRoom(List.of(LOCAL), "二号", Difficulty.HARD, n -> {}, null);
             SpectateClient viewer = new SpectateClient(LOCAL, host.port(), null, events)) {
            events.expect("二号:HARD:false");
            host.close();
            events.expect("CLOSED");
        }
    }

    private static GameSnapshot frame(int seq, int hp) {
        return new GameSnapshot(seq, 20, 200, hp, List.of(new GameSnapshot.Item(Sprite.HERO, 40, 100)));
    }

    private static final class Events implements SpectateClient.Listener {
        final BlockingQueue<Object> events = new LinkedBlockingQueue<>();

        void expect(Object event) throws InterruptedException {
            assertEquals(event, events.poll(6, TimeUnit.SECONDS));
        }

        void record(Object value) {
            events.add(Looper.myLooper() == Looper.getMainLooper() ? value : "Wrong thread");
        }

        @Override public void onReady(String name, Difficulty difficulty, boolean paused) {
            record(name + ":" + difficulty.name() + ":" + paused);
        }
        @Override public void onFrame(GameSnapshot frame) { record(frame); }
        @Override public void onPaused(boolean paused) { record(paused ? "PAUSE" : "RESUME"); }
        @Override public void onEnd(int score) { record("END:" + score); }
        @Override public void onHostLeft() { record("CLOSED"); }
        @Override public void onError(String code) { record("ERROR:" + code); }
    }
}
