package com.paddleup.scoring.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;
import java.util.List;

/**
 * One player in one match: the rule lines that made the points and their total. With no stored row
 * {@code total} and {@code chip} are null and {@code lines} is empty ("No points recorded"). {@code
 * owner} is null for a player no franchise owns.
 */
public record BreakdownDto(
    @Schema(requiredMode = REQUIRED) MatchRefDto match,
    @Schema(requiredMode = REQUIRED) PlayerRefDto player,
    @Schema(nullable = true) OwnerDto owner,
    @Schema(nullable = true) BigDecimal total,
    @Schema(requiredMode = REQUIRED) List<PointsLineDto> lines,
    @Schema(nullable = true) String chip) {}
