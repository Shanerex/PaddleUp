package com.paddleup.auction.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;

/**
 * The start instant, in UTC; it must be in the future. {@code mode} is {@code fresh} (no retention)
 * or {@code continue} (previous squads and a retention window); absent takes the pack's default and
 * is ignored on a reschedule unless it differs from the mode already scheduled, which is refused. A
 * Continue schedule needs {@code retentionCloseAt}, in the future and before the start.
 */
public record ScheduleRequest(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) Instant startsAt,
    @Schema(allowableValues = {"fresh", "continue"}) String mode,
    Instant retentionCloseAt) {}
