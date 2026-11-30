package com.paddleup.scoring.model;

import java.time.Instant;
import java.util.Locale;
import java.util.UUID;

/** Where a dataset match stands for ingestion; absent until a run has looked at it. */
public record MatchState(
    String matchId, Status status, Instant completedAt, UUID lastRunId, int attempts) {

  /** Not completed at the provider, applied, or the last fetch failed. */
  public enum Status {
    NOT_COMPLETED,
    APPLIED,
    FAILED;

    public String db() {
      return name().toLowerCase(Locale.ROOT);
    }

    public static Status of(String db) {
      return valueOf(db.toUpperCase(Locale.ROOT));
    }
  }
}
