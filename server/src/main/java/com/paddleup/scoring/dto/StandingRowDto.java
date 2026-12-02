package com.paddleup.scoring.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * One franchise in the standings. Equal totals share a {@code rank}. {@code last} is the points of
 * the latest scored match and {@code trend} those of the last 6 scored matches, oldest first.
 * {@code movement} is the rank before the latest scored match minus the rank now (positive is a
 * climb); null until two matches are scored. {@code mine} marks the caller's franchise.
 */
public record StandingRowDto(
    @Schema(requiredMode = REQUIRED) UUID franchiseId,
    @Schema(requiredMode = REQUIRED) String name,
    @Schema(requiredMode = REQUIRED) String shortName,
    @Schema(requiredMode = REQUIRED) String colour,
    @Schema(requiredMode = REQUIRED) int rank,
    @Schema(requiredMode = REQUIRED) BigDecimal total,
    @Schema(requiredMode = REQUIRED) BigDecimal last,
    @Schema(requiredMode = REQUIRED) List<BigDecimal> trend,
    @Schema(nullable = true) Integer movement,
    @Schema(requiredMode = REQUIRED) boolean mine) {}
