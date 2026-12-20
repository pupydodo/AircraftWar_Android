package edu.hitsz.network.lan;

import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import edu.hitsz.application.BattleState;
import edu.hitsz.application.Difficulty;

import static edu.hitsz.network.lan.LanRoom.Role.PLAYER;
import static edu.hitsz.network.lan.LanRoom.Role.SPECTATOR;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 两端经真实 TCP 连接。模拟主线程只处理操作和回调，等待断言在 JUnit 线程完成。 */
public class BattleSessionTest {
    private static final InetAddress LOCAL = InetAddress.getLoopbackAddress();
    // 关闭后网络线程可能还有一次 onClosed 投递，此时不再接收回调。
    private final ExecutorService ui = new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS,
            new LinkedBlockingQueue<>(), new ThreadPoolExecutor.DiscardPolicy());
    private final List<BattleSession> sessions = new ArrayList<>();
    private final Player host = new Player(true);
    private LanRoom room;

    @Before
    public void open() throws IOException {
        room = LanRoom.forBattle(List.of(LOCAL), "双人房", Difficulty.HARD, host.session);
    }

    @After
    public void close() throws Exception {
        try {
            runOnUi(() -> sessions.forEach(BattleSession::close));
        } finally {
            if (room != null) {
                room.close();
            }
            ui.shutdown();
        }
    }

    @Test
    public void damageAndHealingWithoutScoringReachBothPlayersEvenWhileWaiting() throws Exception {
        Player guest = start();
        runOnUi(() -> host.session.update(BattleState.INITIAL));
        guest.expect("STATE 0 300");
        runOnUi(() -> host.session.update(new BattleState(0, 260)));
        guest.expect("STATE 0 260");
        runOnUi(() -> host.session.update(new BattleState(0, 290)));
        guest.expect("STATE 0 290");
        runOnUi(() -> host.session.update(new BattleState(0, 0)));
        guest.expect("STATE 0 0");
        runOnUi(() -> guest.session.update(new BattleState(0, 210)));
        host.expect("STATE 0 210");
        runOnUi(() -> guest.session.update(new BattleState(0, 240)));
        host.expect("STATE 0 240");
    }

    @Test
    public void unchangedStateIsRefreshedUntilDeathAndCannotBeRevived() throws Exception {
        try (Socket player = new Socket(LOCAL, room.port())) {
            BufferedReader input = ready(player);
            runOnUi(host.session::start);
            host.expect("START");
            receive(input, "BATTLE_START");
            runOnUi(() -> host.session.update(new BattleState(0, 250)));
            assertEquals(250, receive(input, "BATTLE_STATE").getInt("hp"));
            assertEquals(250, receive(input, "BATTLE_STATE").getInt("hp"));
            runOnUi(() -> host.session.update(new BattleState(10, 0)));
            assertEquals("DEAD", receive(input, "BATTLE_STATE").getString("status"));
            player.setSoTimeout(1300);
            try {
                input.readLine();
                throw new AssertionError("Unexpected data or disconnect after death");
            } catch (java.net.SocketTimeoutException expected) {
                // 等待超过一次刷新周期，确认没有迟到的存活消息。
            }
        }
    }

    @Test
    public void legacyPlayerCannotTakeTheSeat() throws Exception {
        try (Socket old = new Socket(LOCAL, room.port())) {
            BufferedReader input = reader(old);
            send(old, "{\"type\":\"JOIN\",\"role\":\"PLAYER\",\"version\":1}");
            assertEquals("VERSION_MISMATCH", receive(input, "ERROR").getString("code"));
            assertNull(input.readLine());
        }
        start();
    }

    @Test
    public void deathWithPositiveHpIsRejected() throws Exception {
        try (Socket player = new Socket(LOCAL, room.port())) {
            BufferedReader input = ready(player);
            runOnUi(host.session::start);
            host.expect("START");
            receive(input, "BATTLE_START");
            send(player, "{\"type\":\"BATTLE_STATE\",\"score\":0,\"hp\":20,\"status\":\"DEAD\"}");
            host.expect("ERROR INVALID_MESSAGE");
            assertNull(input.readLine());
        }
    }

    @Test
    public void remotePlayerCannotReviveAfterDeath() throws Exception {
        try (Socket player = new Socket(LOCAL, room.port())) {
            BufferedReader input = ready(player);
            runOnUi(host.session::start);
            host.expect("START");
            receive(input, "BATTLE_START");
            send(player, "{\"type\":\"BATTLE_STATE\",\"score\":0,\"hp\":0,\"status\":\"DEAD\"}");
            host.expect("STATE 0 0");
            send(player, "{\"type\":\"BATTLE_STATE\",\"score\":0,\"hp\":20,\"status\":\"ALIVE\"}");
            host.expect("ERROR INVALID_MESSAGE");
            assertNull(input.readLine());
        }
    }

    @Test
    public void hostFinishesFirstAndKeepsReceivingGuestScoresUntilBothFinish() throws Exception {
        Player guest = start();
        runOnUi(() -> guest.session.update(new BattleState(10, 270)));
        host.expect("STATE 10 270");
        runOnUi(() -> host.session.update(new BattleState(20, 270)));
        guest.expect("STATE 20 270");
        runOnUi(() -> {
            host.session.update(new BattleState(30, 0));
            // 重复或迟到的游戏回调不能更改已锁定的成绩。
            host.session.update(new BattleState(999, 270));
            host.session.update(new BattleState(999, 0));
        });
        guest.expect("STATE 30 0");
        runOnUi(() -> guest.session.update(new BattleState(40, 270)));
        host.expect("STATE 40 270");
        runOnUi(() -> guest.session.update(new BattleState(50, 0)));
        host.expect("STATE 50 0");
        host.expect("RESULT 30 50");
        guest.expect("RESULT 50 30");
    }

    @Test
    public void guestFinishesFirstAndZeroIsAValidFinalScoreForBoth() throws Exception {
        Player guest = start();
        runOnUi(() -> guest.session.update(new BattleState(0, 0)));
        host.expect("STATE 0 0");
        runOnUi(() -> host.session.update(new BattleState(0, 0)));
        guest.expect("STATE 0 0");
        host.expect("RESULT 0 0");
        guest.expect("RESULT 0 0");
    }

    @Test
    public void lobbyVacancyCanBeFilledButLeavingDuringPlayDoesNotAwardVictory() throws Exception {
        Player first = join();
        runOnUi(first.session::close);
        host.expect("READY false");
        Player second = start();
        runOnUi(() -> host.session.update(new BattleState(90, 0)));
        second.expect("STATE 90 0");
        runOnUi(second.session::close);
        host.expectError();
    }

    @Test
    public void guestLosingTheRoomWhileWaitingForHostDoesNotGetAResult() throws Exception {
        Player guest = start();
        runOnUi(() -> guest.session.update(new BattleState(80, 0)));
        host.expect("STATE 80 0");
        room.close();
        guest.expectError();
    }

    @Test
    public void rejectsSpectatorsAndExtraPlayersAndSendsOnlyPlayerState() throws Exception {
        try (Socket player = new Socket(LOCAL, room.port())) {
            BufferedReader input = ready(player);
            expectRejection(SPECTATOR, "BATTLE_ONLY");
            expectRejection(PLAYER, "PLAYER_SLOT_TAKEN");
            runOnUi(host.session::start);
            host.expect("START");
            receive(input, "BATTLE_START");
            runOnUi(() -> {
                host.session.update(new BattleState(10, 270));
                host.session.update(new BattleState(10, 270));
            });
            JSONObject score = receive(input, "BATTLE_STATE");
            assertEquals(4, score.length());
            assertEquals(270, score.getInt("hp"));
            assertEquals("ALIVE", score.getString("status"));
            assertEquals(10, score.getInt("score"));
            runOnUi(() -> host.session.update(new BattleState(20, 0)));
            JSONObject finish = receive(input, "BATTLE_STATE");
            assertEquals(4, finish.length());
            assertEquals(0, finish.getInt("hp"));
            assertEquals("DEAD", finish.getString("status"));
            assertEquals(20, finish.getInt("score"));
            send(player, "{\"type\":\"BATTLE_STATE\",\"hp\":0,\"status\":\"DEAD\",\"score\":10}");
            host.expect("STATE 10 0");
            host.expect("RESULT 20 10");
            JSONObject result = receive(input, "BATTLE_RESULT");
            assertEquals(3, result.length());
            assertEquals(20, result.getInt("host"));
            assertEquals(10, result.getInt("guest"));
        }
    }

    @Test
    public void aLowerFinalScoreCannotReplaceTheLastLiveScore() throws Exception {
        try (Socket player = new Socket(LOCAL, room.port())) {
            BufferedReader input = ready(player);
            runOnUi(host.session::start);
            host.expect("START");
            receive(input, "BATTLE_START");
            send(player, "{\"type\":\"BATTLE_STATE\",\"hp\":270,\"status\":\"ALIVE\",\"score\":40}");
            host.expect("STATE 40 270");
            send(player, "{\"type\":\"BATTLE_STATE\",\"hp\":0,\"status\":\"DEAD\",\"score\":30}");
            host.expect("ERROR INVALID_MESSAGE");
            assertNull(input.readLine());
        }
    }

    @Test
    public void theGuestChecksTheResultAgainstBothLockedScores() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, LOCAL)) {
            server.setSoTimeout(3000);
            Player guest = new Player(false);
            runOnUi(() -> guest.session.connect(LOCAL, server.getLocalPort(), null));
            try (Socket client = server.accept()) {
                BufferedReader input = reader(client);
                assertEquals("PLAYER", receive(input, "JOIN").getString("role"));
                send(client, "{\"type\":\"JOINED\",\"version\":2,\"name\":\"双人房\","
                        + "\"role\":\"PLAYER\",\"difficulty\":\"HARD\",\"status\":\"WAITING\"}");
                guest.expect("JOIN 双人房 HARD");
                receive(input, "BATTLE_READY");
                send(client, "{\"type\":\"BATTLE_START\"}");
                guest.expect("START");
                send(client, "{\"type\":\"BATTLE_STATE\",\"hp\":0,\"status\":\"DEAD\",\"score\":90}");
                guest.expect("STATE 90 0");
                runOnUi(() -> guest.session.update(new BattleState(100, 0)));
                assertEquals(100, receive(input, "BATTLE_STATE").getInt("score"));
                send(client, "{\"type\":\"BATTLE_RESULT\",\"host\":110,\"guest\":100}");
                guest.expect("ERROR INVALID_MESSAGE");
                assertNull(input.readLine());
            }
        }
    }

    private BufferedReader ready(Socket player) throws Exception {
        BufferedReader input = reader(player);
        send(player, LanRoom.join(PLAYER));
        assertEquals("PLAYER", receive(input, "JOINED").getString("role"));
        send(player, "{\"type\":\"BATTLE_READY\"}");
        host.expect("READY true");
        return input;
    }

    private void expectRejection(LanRoom.Role role, String code) throws Exception {
        try (Socket client = new Socket(LOCAL, room.port())) {
            BufferedReader in = reader(client);
            send(client, LanRoom.join(role));
            assertEquals(code, receive(in, "ERROR").getString("code"));
            assertNull(in.readLine());
        }
    }

    private static BufferedReader reader(Socket socket) throws IOException {
        socket.setSoTimeout(3000);
        return new BufferedReader(new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
    }

    private static void send(Socket socket, String message) throws IOException {
        socket.getOutputStream().write((message + "\n").getBytes(StandardCharsets.UTF_8));
    }

    private static JSONObject receive(BufferedReader in, String type) throws Exception {
        String line = in.readLine();
        assertNotNull("Expected " + type, line);
        JSONObject message = new JSONObject(line);
        assertEquals(type, message.getString("type"));
        return message;
    }

    private void runOnUi(Runnable action) throws Exception {
        ui.submit(action).get(3, TimeUnit.SECONDS);
    }

    private Player join() throws Exception {
        Player guest = new Player(false);
        runOnUi(() -> guest.session.connect(LOCAL, room.port(), null));
        guest.expect("JOIN 双人房 HARD");
        host.expect("READY true");
        return guest;
    }

    private Player start() throws Exception {
        Player guest = join();
        runOnUi(host.session::start);
        host.expect("START");
        guest.expect("START");
        return guest;
    }

    private final class Player implements BattleSession.Listener {
        final BattleSession session;
        final BlockingQueue<String> events = new LinkedBlockingQueue<>();

        Player(boolean isHost) {
            session = new BattleSession(isHost, ui, this);
            sessions.add(session);
        }

        @Override public void onJoined(String name, Difficulty difficulty) {
            events.add("JOIN " + name + " " + difficulty.name());
        }
        @Override public void onReady(boolean ready) { events.add("READY " + ready); }
        @Override public void onBattleStart() { events.add("START"); }
        @Override public void onOpponent(BattleState state) {
            events.add("STATE " + state.score() + " " + state.hp());
        }
        @Override public void onResult(int mine, int opponent) { events.add("RESULT " + mine + " " + opponent); }
        @Override public void onError(String code) { events.add("ERROR " + code); }

        void expect(String expected) throws InterruptedException {
            assertEquals(expected, events.poll(3, TimeUnit.SECONDS));
        }

        void expectError() throws InterruptedException {
            String event = events.poll(3, TimeUnit.SECONDS);
            assertNotNull("Expected disconnection", event);
            assertTrue(event, event.startsWith("ERROR "));
        }
    }
}
