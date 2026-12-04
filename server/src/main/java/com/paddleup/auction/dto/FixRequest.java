package com.paddleup.auction.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * A Commissioner fix for one franchise's flag, after the auction has ended. {@code intentId} is
 * chosen by the client and makes a resend harmless. {@code lot} names the unsold lot to assign at
 * base price; {@code reason} is why the minimum is waived.
 */
public record FixRequest(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID intentId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID franchiseId,
    Integer lot,
    String reason) {}
