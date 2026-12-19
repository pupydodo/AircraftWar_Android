package edu.hitsz.network.lan;

import org.json.JSONException;
import org.json.JSONObject;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

import edu.hitsz.application.Difficulty;
import edu.hitsz.application.GameSnapshot;
import edu.hitsz.application.Sprite;

import static edu.hitsz.network.lan.LanRoom.Role.PLAYER;
import static edu.hitsz.network.lan.LanRoom.Role.SPECTATOR;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

public class LanRoomTest {
    private static final InetAddress LOCAL = InetAddress.getLoopbackAddress();
    private final BlockingQueue<Integer> counts = new LinkedBlockingQueue<>();

    private LanRoom openRoom(LanRoom.BattleHandler battle) throws IOException {
        return new LanRoom(List.of(LOCAL), "一号房间", Difficulty.HARD, counts::add, battle);
    }

    @Test
    public void joiningWhileWaitingLiveOrPausedRestoresCorrectSnapshotAndFinalScore() throws Exception {
        try (LanRoom room = openRoom(null); Client first = new Client(room, SPECTATOR)) {
            first.welcome("WAITING", SPECTATOR);
            room.publish(frame(1));
            first.expectFrame(1);
            try (Client live = new Client(room, SPECTATOR)) {
                live.welcome("LIVE", SPECTATOR);
                live.expectFrame(1);
                room.setPaused(true);
                room.publish(frame(2));
                first.receive("PAUSE");
                live.receive("PAUSE");
                try (Client late = new Client(room, SPECTATOR)) {
                    late.welcome("PAUSED", SPECTATOR);
                    late.expectFrame(1);
                    assertEquals(1, take(counts).intValue());
                    assertEquals(2, take(counts).intValue());
                    assertEquals(3, take(counts).intValue());
                    room.setPaused(false);
                    room.publish(frame(3));
                    room.end(90);
                    for (Client client : List.of(first, live, late)) {
                        client.receive("RESUME");
                        client.expectFrame(3);
                        assertEquals(90, client.receive("END").getInt("score"));
                        client.expectClosed();
                    }
                }
            }
        }
    }

    @Test
    public void rejectsIncompatibleAndUnauthorisedClientsWithoutAffectingOtherViewers() throws Exception {
        try (LanRoom room = openRoom(null); Client viewer = new Client(room, SPECTATOR)) {
            viewer.welcome("WAITING", SPECTATOR);
            try (Client player = new Client(room, PLAYER);
                 Client unknown = new Client(room, "{\"type\":\"JOIN\",\"role\":\"SPECTATOR\",\"version\":0}");
                 Client spoof = new Client(room, SPECTATOR)) {
                player.reject("SPECTATE_ONLY");
                unknown.reject("VERSION_MISMATCH");
                spoof.welcome("WAITING", SPECTATOR);
                spoof.send("{\"type\":\"BATTLE_SCORE\",\"role\":\"PLAYER\",\"score\":999}");
                spoof.reject("FORBIDDEN");
                assertEquals(1, take(counts).intValue());
                assertEquals(2, take(counts).intValue());
                assertEquals(1, take(counts).intValue());
            }
            room.close();
            viewer.receive("CLOSED");
            viewer.expectClosed();
        }
    }

    @Test
    public void reservesOnePlayerSlotAndRoutesOnlyBattleMessages() throws Exception {
        BlockingQueue<String> events = new LinkedBlockingQueue<>();
        LanRoom.BattleHandler battle = new LanRoom.BattleHandler() {
            @Override public void onPlayerJoined(LanConnection player) { events.add("JOIN"); }
            @Override public void onPlayerLeft() { events.add("LEAVE"); }
            @Override public void onPlayerMessage(LanConnection player, JSONObject message) {
                events.add(message.optString("type"));
                player.send("{\"type\":\"BATTLE_ACK\"}");
            }
        };
        try (LanRoom room = openRoom(battle); Client viewer = new Client(room, SPECTATOR)) {
            viewer.welcome("WAITING", SPECTATOR);
            try (Client first = new Client(room, PLAYER)) {
                first.welcome("WAITING", PLAYER);
                assertEquals("JOIN", take(events));
                try (Client duplicate = new Client(room, PLAYER)) {
                    duplicate.reject("PLAYER_SLOT_TAKEN");
                }
                room.publish(frame(1));
                first.send("{\"type\":\"BATTLE_STATE\"}");
                assertEquals("BATTLE_STATE", take(events));
                first.receive("BATTLE_ACK");
                viewer.expectFrame(1);
            }
            assertEquals("LEAVE", take(events));
            try (Client second = new Client(room, PLAYER)) {
                second.welcome("LIVE", PLAYER);
                assertEquals("JOIN", take(events));
                second.send("{\"type\":\"END\",\"score\":99}");
                second.reject("FORBIDDEN");
                assertEquals("LEAVE", take(events));
            }
            room.end(90);
            assertEquals(90, viewer.receive("END").getInt("score"));
        }
    }

    private static GameSnapshot frame(int seq) {
        return new GameSnapshot(seq, 100 + seq, 90, 300,
                List.of(new GameSnapshot.Item(Sprite.HERO, 256, 685)));
    }

    private static <T> T take(BlockingQueue<T> events) throws InterruptedException {
        T value = events.poll(3, TimeUnit.SECONDS);
        assertNotNull("Missing room event", value);
        return value;
    }

    private static final class Client implements AutoCloseable {
        final Socket socket;
        final BufferedReader in;

        Client(LanRoom room, LanRoom.Role role) throws IOException {
            this(room, LanRoom.join(role));
        }

        Client(LanRoom room, String request) throws IOException {
            socket = new Socket(LOCAL, room.port());
            socket.setSoTimeout(3000);
            in = new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
            send(request);
        }

        void send(String line) throws IOException {
            socket.getOutputStream().write((line + "\n").getBytes(StandardCharsets.UTF_8));
        }

        JSONObject receive(String type) throws IOException, JSONException {
            String line = in.readLine();
            assertNotNull("Expected " + type, line);
            JSONObject message = new JSONObject(line);
            assertEquals(type, message.getString("type"));
            return message;
        }

        void welcome(String status, LanRoom.Role role) throws IOException, JSONException {
            JSONObject hello = receive("JOINED");
            assertEquals(LanRoom.VERSION, hello.getInt("version"));
            assertEquals("一号房间", hello.getString("name"));
            assertEquals("HARD", hello.getString("difficulty"));
            assertEquals(status, hello.getString("status"));
            assertEquals(role.name(), hello.getString("role"));
        }

        void expectFrame(int seq) throws IOException, JSONException {
            assertEquals(frame(seq), GameSnapshot.fromJson(receive("FRAME")));
        }

        void reject(String error) throws IOException, JSONException {
            assertEquals(error, receive("ERROR").getString("code"));
            expectClosed();
        }

        void expectClosed() throws IOException {
            assertNull(in.readLine());
        }

        @Override public void close() throws IOException { socket.close(); }
    }
}
