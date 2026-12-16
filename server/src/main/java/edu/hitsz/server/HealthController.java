package edu.hitsz.server;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {
    @GetMapping("/api/health")
    public Health health() {
        return new Health("aircraftwar", "ok");
    }

    public record Health(String service, String status) {}
}
