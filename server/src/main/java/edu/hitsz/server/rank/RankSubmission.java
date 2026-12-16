package edu.hitsz.server.rank;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

/** 用 Integer 区分缺失字段和合法的零分、零秒。 */
public record RankSubmission(
        @NotBlank String playerName,
        @NotNull Difficulty difficulty,
        @NotNull @PositiveOrZero Integer score,
        @NotNull @PositiveOrZero Integer duration) {
}
