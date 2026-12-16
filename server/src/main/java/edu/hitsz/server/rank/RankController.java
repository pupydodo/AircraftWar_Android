package edu.hitsz.server.rank;

import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/ranks")
public class RankController {
    private final RankRepository ranks;

    public RankController(RankRepository ranks) {
        this.ranks = ranks;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public RankEntry submit(@Valid @RequestBody RankSubmission submission) {
        return ranks.save(submission);
    }

    @GetMapping
    public List<RankEntry> list(@RequestParam("difficulty") Difficulty difficulty) {
        return ranks.findByDifficulty(difficulty);
    }
}
