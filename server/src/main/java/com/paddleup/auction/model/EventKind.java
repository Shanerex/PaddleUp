package com.paddleup.auction.model;

import java.util.Arrays;
import java.util.Locale;

/**
 * Every kind of change an auction can log. The lifeline kinds (FR-48) are reserved for the advisor
 * spec: they carry type, lot and time only, and nothing here writes them yet. The flag kinds are
 * the Commissioner's post-auction fixes (FR-52): an unsold player assigned at base, or a squad
 * minimum waived with a reason.
 */
public enum EventKind {
  SCHEDULED,
  RESCHEDULED,
  START_REFUSED,
  AUCTION_STARTED,
  LOT_OPENED,
  BID_ACCEPTED,
  PASSED,
  LOT_SOLD,
  LOT_UNSOLD,
  LOT_RESUMED,
  AUCTION_ENDED,
  START_NOW,
  PAUSED,
  RESUMED,
  LOT_SKIPPED,
  LOT_REOPENED,
  ADJOURNED,
  RESUME_TIME_CHANGED,
  LOT_TIMER_CHANGED,
  RESUME_LOBBY_OPENED,
  MAIN_DONE,
  NOMINATING_OPENED,
  PICKS_SUBMITTED,
  ROUND_STARTED,
  LIFELINE_SPENT,
  LIFELINE_REFUNDED,
  FLAG_ASSIGNED,
  FLAG_WAIVED,
  RETENTION_SAVED,
  RETENTION_CLOSED,
  POOL_SHORT,
  RTM_OFFERED,
  RTM_INVOKED,
  RTM_PASSED,
  RTM_RAISED,
  RTM_HELD,
  RTM_MATCHED,
  RTM_DECLINED,
  RTM_REVERSED;

  /** The wire and database form, such as {@code bid_accepted}. */
  public String value() {
    return name().toLowerCase(Locale.ROOT);
  }

  public static EventKind fromValue(String value) {
    return Arrays.stream(values())
        .filter(k -> k.value().equals(value))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("Unknown event kind: " + value));
  }
}
