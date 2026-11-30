package com.paddleup.scoring.model;

import java.util.Locale;

/** What one run did with one match. {@code held} counts the rows kept unscored. */
public record IngestRunMatch(String matchId, Result result, int held, boolean reused) {

  /** The result for a match in a run. */
  public enum Result {
    APPLIED,
    UNCHANGED,
    NOT_COMPLETED,
    FAILED,
    NOT_FETCHED,
    REFUSED;

    public String db() {
      return name().toLowerCase(Locale.ROOT);
    }

    public static Result of(String db) {
      return valueOf(db.toUpperCase(Locale.ROOT));
    }
  }
}
