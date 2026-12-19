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
    public void hostFinishesFirstAndKeepsReceivingGuestScoresUntilBothFinish() throws Exception {
        Player guest = start();
        runOnUi(() -> guest.session.score(10));
        host.expect("SCORE 10");
        runOnUi(() -> host.session.score(20));
        guest.expect("SCORE 20");
        runOnUi(() -> {
            host.session.finish(30);
            // 重复或迟到的游戏回调不能更改已锁定的成绩。
            host.session.score(999);
            host.session.finish(999);
        });
        guest.expect("FINISH 30");
        runOnUi(() -> guest.session.score(40));
        host.expect("SCORE 40");
        runOnUi(() -> guest.session.finish(50));
        host.expect("FINISH 50");
        host.expect("RESULT 30 50");
        guest.expect("RESULT 50 30");
    }

    @Test
    public void guestFinishesFirstAndZeroIsAValidFinalScoreForBoth() throws Exception {
        Player guest = start();
        runOnUi(() -> guest.session.finish(0));
        host.expect("FINISH 0");
        runOnUi(() -> host.session.finish(0));
        guest.expect("FINISH 0");
        host.expect("RESULT 0 0");
        guest.expect("RESULT 0 0");
    }

    @Test
    public void lobbyVacancyCanBeFilledButLeavingDuringPlayDoesNotAwardVictory() throws Exception {
        Player first = join();
        runOnUi(first.session::close);
        host.expect("READY false");
        Player second = start();
        runOnUi(() -> host.session.finish(90));
        second.expect("FINISH 90");
        runOnUi(second.session::close);
        host.expectError();
    }

    @Test
    public void guestLosingTheRoomWhileWaitingForHostDoesNotGetAResult() throws Exception {
        Player guest = start();
        runOnUi(() -> guest.session.finish(80));
        host.expect("FINISH 80");
        room.close();
        guest.expectError();
    }

    @Test
    public void rejectsSpectatorsAndExtraPlayersAndSendsOnlyScoresToThePlayer() throws Exception {
        try (Socket player = new Socket(LOCAL, room.port())) {
            BufferedReader input = ready(player);
            expectRejection(SPECTATOR, "BATTLE_ONLY");
            expectRejection(PLAYER, "PLAYER_SLOT_TAKEN");
            runOnUi(host.session::start);
            host.expect("START");
            receive(input, "BATTLE_START");
            runOnUi(() -> {
                host.session.score(10);
                host.session.score(10);
            });
            JSONObject score = receive(input, "BATTLE_SCORE");
            assertEquals(2, score.length());
            assertEquals(10, score.getInt("score"));
            runOnUi(() -> host.session.finish(20));
            JSONObject finish = receive(input, "BATTLE_FINISH");
            assertEquals(2, finish.length());
            assertEquals(20, finish.getInt("score"));
            send(player, "{\"type\":\"BATTLE_FINISH\",\"score\":10}");
            host.expect("FINISH 10");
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
            send(player, "{\"type\":\"BATTLE_SCORE\",\"score\":40}");
            host.expect("SCORE 40");
            send(player, "{\"type\":\"BATTLE_FINISH\",\"score\":30}");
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
                send(client, "{\"type\":\"JOINED\",\"version\":1,\"name\":\"双人房\","
                        + "\"role\":\"PLAYER\",\"difficulty\":\"HARD\",\"status\":\"WAITING\"}");
                guest.expect("JOIN 双人房 HARD");
                receive(input, "BATTLE_READY");
                send(client, "{\"type\":\"BATTLE_START\"}");
                guest.expect("START");
                send(client, "{\"type\":\"BATTLE_FINISH\",\"score\":90}");
                guest.expect("FINISH 90");
                runOnUi(() -> guest.session.finish(100));
                assertEquals(100, receive(input, "BATTLE_FINISH").getInt("score"));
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
        @Override public void onOpponent(int score, boolean finished) {
            events.add((finished ? "FINISH " : "SCORE ") + score);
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
