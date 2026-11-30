package com.paddleup.scoring.exception;

import java.time.Instant;
import java.util.UUID;

/**
 * An ingestion trigger was refused and its record kept. {@code code} is run_active or no_provider
 * (409) or cooldown, room_budget or daily_budget (429, with {@code retryAt}). {@code runId} is the
 * active run for run_active and the refused record otherwise.
 */
public class RunRefusedException extends RuntimeException {

  private final String code;
  private final UUID runId;
  private final Instant retryAt;

  public RunRefusedException(String code, UUID runId, Instant retryAt) {
    super(code);
    this.code = code;
    this.runId = runId;
    this.retryAt = retryAt;
  }

  public String code() {
    return code;
  }

  public UUID runId() {
    return runId;
  }

  public Instant retryAt() {
    return retryAt;
  }

  /** True for 429, false for 409. */
  public boolean rateLimited() {
    return retryAt != null;
  }
}
