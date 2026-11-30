package com.paddleup.packs.exception;

/**
 * A data adapter's provider call failed. {@code retryable} is true for a timeout, a 5xx or a
 * transient rate limit and false for anything the provider will answer the same way again. {@code
 * quotaExhausted} marks the provider saying its quota for the day is used up: it is never
 * retryable, and the caller stops spending calls on that provider for the rest of the day. The
 * message is safe to log and to show: it never holds a URL or a key.
 */
public class AdapterCallException extends RuntimeException {

  private final boolean retryable;
  private final boolean quotaExhausted;

  public AdapterCallException(boolean retryable, String safeMessage) {
    this(retryable, false, safeMessage);
  }

  private AdapterCallException(boolean retryable, boolean quotaExhausted, String safeMessage) {
    super(safeMessage);
    this.retryable = retryable;
    this.quotaExhausted = quotaExhausted;
  }

  /** The provider's daily quota is used up: not retryable, and no further call today. */
  public static AdapterCallException quotaExhausted(String safeMessage) {
    return new AdapterCallException(false, true, safeMessage);
  }

  public boolean retryable() {
    return retryable;
  }

  /** True when the provider said its quota for the day is gone. */
  public boolean quotaExhausted() {
    return quotaExhausted;
  }
}
