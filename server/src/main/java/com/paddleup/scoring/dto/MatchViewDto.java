package com.paddleup.scoring.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * One match: every franchise's points, best first, and the caller's players with points ({@code
 * mine} is empty for a caller without a franchise). A match with no stored rows has empty lists.
 */
public record MatchViewDto(
    @Schema(requiredMode = REQUIRED) MatchRefDto match,
    @Schema(requiredMode = REQUIRED) List<MatchFranchiseDto> franchises,
    @Schema(requiredMode = REQUIRED) List<MatchPlayerPointsDto> mine) {}
