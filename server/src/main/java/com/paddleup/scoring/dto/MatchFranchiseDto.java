package com.paddleup.scoring.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.UUID;

/**
 * One franchise's points in one match. {@code scorers} counts its players with a stored row. Equal
 * points share a {@code rank}.
 */
public record MatchFranchiseDto(
    @Schema(requiredMode = REQUIRED) UUID franchiseId,
    @Schema(requiredMode = REQUIRED) String name,
    @Schema(requiredMode = REQUIRED) String shortName,
    @Schema(requiredMode = REQUIRED) String colour,
    @Schema(requiredMode = REQUIRED) int rank,
    @Schema(requiredMode = REQUIRED) BigDecimal points,
    @Schema(requiredMode = REQUIRED) int scorers,
    @Schema(requiredMode = REQUIRED) boolean mine) {}
