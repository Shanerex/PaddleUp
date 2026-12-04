package com.paddleup.auction.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;

/**
 * The summary of an ended auction (FR-52): when it closed, how many players were up, how many ended
 * in a squad and how many are still unsold, how many flags are open, and every franchise's squad,
 * spend and purse left with its unmet minimums.
 */
public record SummaryDto(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant closedAt,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int lots,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int sold,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int unsold,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int openFlags,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<SummaryFranchiseDto> franchises) {}
