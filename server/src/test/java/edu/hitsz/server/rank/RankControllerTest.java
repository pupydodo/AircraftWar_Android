package edu.hitsz.server.rank;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:sqlite::memory:")
class RankControllerTest {
    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate client;

    @Autowired
    private JdbcTemplate database;

    private String url;

    @BeforeEach
    void resetMemoryDatabase() {
        url = "http://127.0.0.1:" + port + "/api/ranks";
        database.update("DELETE FROM ranks");
    }

    @Test
    void storesGameTimeAndAssignsServerFields() {
        long before = System.currentTimeMillis();
        RankEntry entry = submit("  小明's  ", Difficulty.NORMAL, 0, 72);
        assertTrue(entry.id() > 0);
        assertTrue(entry.createdAt() >= before && entry.createdAt() <= System.currentTimeMillis());
        assertEquals("小明's", entry.playerName());
        assertEquals(Difficulty.NORMAL, entry.difficulty());
        assertEquals(0, entry.score());
        assertEquals(72, entry.duration());
        assertArrayEquals(new RankEntry[]{entry}, list(Difficulty.NORMAL));
    }

    @Test
    void filtersByDifficultyAndBreaksTiesById() {
        RankEntry low = submit("123", Difficulty.EASY, 20, 0);
        assertEquals("123", low.playerName());
        RankEntry first = submit("乙", Difficulty.EASY, 90, 12);
        RankEntry second = submit("丙", Difficulty.EASY, 90, 9);
        RankEntry hard = submit("丁", Difficulty.HARD, 120, 6);
        assertArrayEquals(new RankEntry[]{first, second, low}, list(Difficulty.EASY));
        assertArrayEquals(new RankEntry[]{hard}, list(Difficulty.HARD));
        assertEquals(0, list(Difficulty.NORMAL).length);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{}",
            "{\"playerName\":123,\"difficulty\":\"EASY\",\"score\":1,\"duration\":2}",
            "{\"playerName\":true,\"difficulty\":\"EASY\",\"score\":1,\"duration\":2}",
            "{\"playerName\":\"  \",\"difficulty\":\"EASY\",\"score\":1,\"duration\":2}",
            "{\"playerName\":\"A\",\"difficulty\":\"OTHER\",\"score\":1,\"duration\":2}",
            "{\"playerName\":\"A\",\"difficulty\":1,\"score\":1,\"duration\":2}",
            "{\"playerName\":\"A\",\"difficulty\":\"EASY\",\"duration\":2}",
            "{\"playerName\":\"A\",\"difficulty\":\"EASY\",\"score\":-1,\"duration\":2}",
            "{\"playerName\":\"A\",\"difficulty\":\"EASY\",\"score\":0.5,\"duration\":2}",
            "{\"playerName\":\"A\",\"difficulty\":\"EASY\",\"score\":\"1\",\"duration\":2}",
            "{\"playerName\":\"A\",\"difficulty\":\"EASY\",\"score\":1,\"duration\":-2}"
    })
    void refusesInvalidScoresWithoutSaving(String json) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        var response = client.postForEntity(url, new HttpEntity<>(json, headers), String.class);
        assertEquals(400, response.getStatusCode().value());
        assertEquals(0, database.queryForObject("SELECT COUNT(*) FROM ranks", Integer.class));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "?difficulty=", "?difficulty=UNKNOWN"})
    void requiresKnownDifficulty(String query) {
        assertEquals(400, client.getForEntity(url + query, String.class).getStatusCode().value());
    }

    private RankEntry submit(String name, Difficulty mode, int score, int duration) {
        var submission = new RankSubmission(name, mode, score, duration);
        var response = client.postForEntity(url, submission, RankEntry.class);
        assertEquals(201, response.getStatusCode().value());
        return response.getBody();
    }

    private RankEntry[] list(Difficulty mode) {
        var response = client.getForEntity(url + "?difficulty=" + mode, RankEntry[].class);
        assertEquals(200, response.getStatusCode().value());
        return response.getBody();
    }
}
