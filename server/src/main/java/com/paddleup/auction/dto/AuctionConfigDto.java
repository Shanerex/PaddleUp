package com.paddleup.auction.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * The rules the live auction plays by. {@code lotSeconds} is the lot timer in force, which the next
 * lot to open uses; {@code openLotSeconds} is the value the open (or last) lot opened with, the one
 * its bids reset to. {@code nextLotNo} is the lot at the head of the queue, null when none is left.
 */
public record AuctionConfigDto(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int lotSeconds,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int openLotSeconds,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int gapSeconds,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<StepDto> ladder,
    Integer nextLotNo) {}
