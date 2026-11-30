package com.paddleup.scoring.model;

import java.util.UUID;

/** A provider row kept raw and unscored; {@code field} names the offending stat when known. */
public record HeldRow(
    String matchId,
    String providerPlayerId,
    String raw,
    String reason,
    String field,
    UUID alertId) {}
