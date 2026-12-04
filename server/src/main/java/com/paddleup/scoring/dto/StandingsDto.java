package com.paddleup.scoring.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * The room's standings, best first. {@code matchesScored} counts the matches with stored points;
 * with none, every franchise is on 0 at rank 1.
 */
public record StandingsDto(
    @Schema(requiredMode = REQUIRED) int matchesScored,
    @Schema(requiredMode = REQUIRED) List<StandingRowDto> rows) {}
