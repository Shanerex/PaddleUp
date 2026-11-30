package com.paddleup.scoring.model;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/** An admin alert: an unmapped provider player, or a line that failed validation. */
public record IngestAlert(
    UUID id,
    UUID datasetId,
    Kind kind,
    String providerPlayerId,
    String matchId,
    String reason,
    Status status,
    Instant createdAt,
    UUID resolvedBy,
    Instant resolvedAt) {

  /** What the alert is about. */
  public enum Kind {
    UNMAPPED,
    INVALID_ROW;

    public String db() {
      return name().toLowerCase(Locale.ROOT);
    }

    public static Kind of(String db) {
      return valueOf(db.toUpperCase(Locale.ROOT));
    }
  }

  /** Open until an admin maps or dismisses it. */
  public enum Status {
    OPEN,
    MAPPED,
    DISMISSED;

    public String db() {
      return name().toLowerCase(Locale.ROOT);
    }

    public static Status of(String db) {
      return valueOf(db.toUpperCase(Locale.ROOT));
    }
  }
}
