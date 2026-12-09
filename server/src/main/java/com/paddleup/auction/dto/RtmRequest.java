package com.paddleup.auction.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/**
 * A right-to-match decision on the open lot: {@code action} is invoke, pass, raise, hold, match or
 * decline. {@code amount} is used by raise only, and must be at or above the next increment.
 */
public record RtmRequest(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID intentId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Integer lot,
    @Schema(
            requiredMode = Schema.RequiredMode.REQUIRED,
            allowableValues = {"invoke", "pass", "raise", "hold", "match", "decline"})
        String action,
    Long amount) {}
