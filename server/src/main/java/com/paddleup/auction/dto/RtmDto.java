package com.paddleup.auction.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * The right-to-match offer on the open lot. {@code step} is {@code offer}, {@code raise} or {@code
 * match}; the step's deadline is the state's {@code deadline}. {@code standing} is the amount the
 * winner holds the lot at ({@code offered} is the amount the offer was made at, before any raise),
 * {@code nextRaise} the lowest amount the winner may raise to, and {@code stepSeconds} the length
 * of the step's timer.
 */
public record RtmDto(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String step,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID rtmFranchiseId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID winnerFranchiseId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long offered,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long standing,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long nextRaise,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int stepSeconds) {}
