package com.paddleup.scoring.model;

import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * One ingestion run record. The counts are of matches by result and equal the run's rows in
 * ingest_run_matches. {@code actor} is null for the nightly schedule.
 */
public record IngestRun(
    UUID id,
    UUID datasetId,
    Trigger trigger,
    UUID actor,
    UUID roomId,
    Instant startedAt,
    Instant endedAt,
    Outcome outcome,
    String refusal,
    int providerCalls,
    int reusedFetches,
    Counts counts,
    List<String> notFetched) {

  public IngestRun {
    notFetched = notFetched == null ? List.of() : List.copyOf(notFetched);
  }

  /** What started the run. */
  public enum Trigger {
    NIGHTLY,
    ON_DEMAND;

    public String db() {
      return name().toLowerCase(Locale.ROOT);
    }

    public static Trigger of(String db) {
      return valueOf(db.toUpperCase(Locale.ROOT));
    }
  }

  /** How the run stands or ended. */
  public enum Outcome {
    RUNNING,
    OK,
    PARTIAL,
    FAILED,
    INTERRUPTED,
    REFUSED;

    public String db() {
      return name().toLowerCase(Locale.ROOT);
    }

    public static Outcome of(String db) {
      return valueOf(db.toUpperCase(Locale.ROOT));
    }
  }

  /** Matches by result, and the rows held back. */
  public record Counts(
      int applied,
      int unchanged,
      int notCompleted,
      int failed,
      int notFetched,
      int refused,
      int held) {

    public int seen() {
      return applied + unchanged + notCompleted + failed + notFetched + refused;
    }
  }
}
