package com.paddleup.scoring.dto;

import java.time.Instant;
import java.util.UUID;

/** An admin alert: an unmapped provider player or a line that failed validation. */
public record IngestionAlertDto(
    UUID id,
    UUID datasetId,
    String kind,
    String providerPlayerId,
    String matchId,
    String reason,
    String status,
    Instant createdAt,
    Instant resolvedAt) {}
