package com.paddleup.auction.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.UUID;

/**
 * A Commissioner control. {@code intentId} is chosen by the client and makes a resend harmless.
 * {@code action} is one of pause, resume, skip, reopen, adjourn, change_time, resume_now,
 * start_now, open_round, end_auction, end_round or lot_timer. {@code lot} names the lot for skip
 * and reopen, {@code reason} is required by reopen, {@code resumeAt} by adjourn and change_time and
 * {@code seconds} (whole seconds, 5 to 30) by lot_timer.
 */
public record ControlRequest(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID intentId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String action,
    Integer lot,
    String reason,
    Instant resumeAt,
    @Schema(description = "Lot timer in seconds, 5 to 30; required by lot_timer")
        Integer seconds) {}
