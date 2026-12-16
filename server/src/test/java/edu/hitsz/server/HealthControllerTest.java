package edu.hitsz.server;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.test.web.server.LocalServerPort;

import static org.junit.jupiter.api.Assertions.assertEquals;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:sqlite::memory:")
class HealthControllerTest {
    @LocalServerPort
    private int port;

    @Autowired
    private TestRestTemplate client;

    @Test
    void returnsAircraftWarHealth() {
        var response = client.getForEntity("http://127.0.0.1:" + port + "/api/health",
                HealthController.Health.class);
        assertEquals(200, response.getStatusCode().value());
        assertEquals(new HealthController.Health("aircraftwar", "ok"), response.getBody());
    }
}
