package com.paddleup.scoring.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.math.BigDecimal;

/**
 * A scored match with the caller's franchise result in it. {@code myPoints} and {@code myRank} are
 * null when the caller has no franchise.
 */
public record ScoredMatchDto(
    @Schema(requiredMode = REQUIRED) MatchRefDto match,
    @Schema(nullable = true) BigDecimal myPoints,
    @Schema(nullable = true) Integer myRank) {}
