package com.paddleup.scoring.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * A match as the season screens name it. {@code n} is its place in play order (start, then id) as
 * in the stat entry list, and {@code chip} is the match's source chip as there.
 */
public record MatchRefDto(
    @Schema(requiredMode = REQUIRED) String matchId,
    @Schema(requiredMode = REQUIRED) int n,
    @Schema(nullable = true) String label,
    @Schema(requiredMode = REQUIRED) Instant startsAt,
    @Schema(requiredMode = REQUIRED) String chip) {}
