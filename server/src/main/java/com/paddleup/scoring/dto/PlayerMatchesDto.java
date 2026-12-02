package com.paddleup.scoring.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

/**
 * A player's scored matches, newest first, with the season total they add up to. {@code owner} is
 * null for a player no franchise owns.
 */
public record PlayerMatchesDto(
    @Schema(requiredMode = REQUIRED) PlayerRefDto player,
    @Schema(nullable = true) OwnerDto owner,
    @Schema(requiredMode = REQUIRED) BigDecimal seasonTotal,
    @Schema(requiredMode = REQUIRED) List<PlayerMatchRowDto> rows) {}
