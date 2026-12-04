package com.paddleup.scoring.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * A player's season points: the sum of its stored rows and the number of matches they come from.
 */
public record PlayerSeasonDto(
    @Schema(requiredMode = REQUIRED) UUID poolPlayerId,
    @Schema(requiredMode = REQUIRED) BigDecimal total,
    @Schema(requiredMode = REQUIRED) int matches) {}
