package com.paddleup.scoring.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/** One scored match of a player: its points and where the player's stats came from. */
public record PlayerMatchRowDto(
    @Schema(requiredMode = REQUIRED) MatchRefDto match,
    @Schema(requiredMode = REQUIRED) BigDecimal points,
    @Schema(
            nullable = true,
            description = "PROVIDER, MANUAL or PROVIDER_MANUAL; null when no source is recorded")
        String chip) {}
