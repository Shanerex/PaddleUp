package com.paddleup.auction.service;

import com.paddleup.auction.dto.AuditEntryDto;
import com.paddleup.auction.model.AuctionEvent;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.EventKind;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Maps event kinds to the audit filters and says what each audit row may show. Only the fields
 * listed for a kind leave the server: a lifeline row carries its type and nothing else (the advice
 * stays private), a picks row names the franchise but lists the lots only to that franchise, and no
 * actor id is ever included. Kinds that are plain clock steps (a lot opening or resuming) are not
 * audit entries.
 */
final class AuditViews {

  private AuditViews() {}

  /** The filter a request names; {@code ALL} lists every kind that has a category. */
  enum Filter {
    ALL,
    BIDS,
    PASSES,
    LIFELINES,
    RTM,
    ADMIN;

    String value() {
      return name().toLowerCase(java.util.Locale.ROOT);
    }

    static Optional<Filter> fromValue(String value) {
      return Arrays.stream(values()).filter(f -> f.value().equals(value)).findFirst();
    }
  }

  private static final Map<EventKind, Filter> CATEGORY = new LinkedHashMap<>();

  /** The fields of each kind's payload a member may see. */
  private static final Map<EventKind, List<String>> DETAIL = new LinkedHashMap<>();

  /**
   * Fields of a kind that only the franchise that owns the event may see: a franchise's picks are
   * private, so everyone else sees only that it sent them.
   */
  private static final Map<EventKind, List<String>> PRIVATE = new LinkedHashMap<>();

  static {
    for (EventKind k : List.of(EventKind.BID_ACCEPTED, EventKind.LOT_SOLD, EventKind.LOT_UNSOLD)) {
      CATEGORY.put(k, Filter.BIDS);
    }
    CATEGORY.put(EventKind.PASSED, Filter.PASSES);
    CATEGORY.put(EventKind.LIFELINE_SPENT, Filter.LIFELINES);
    CATEGORY.put(EventKind.LIFELINE_REFUNDED, Filter.LIFELINES);
    for (EventKind k :
        List.of(
            EventKind.SCHEDULED,
            EventKind.RESCHEDULED,
            EventKind.START_REFUSED,
            EventKind.START_NOW,
            EventKind.AUCTION_STARTED,
            EventKind.PAUSED,
            EventKind.RESUMED,
            EventKind.LOT_SKIPPED,
            EventKind.LOT_REOPENED,
            EventKind.ADJOURNED,
            EventKind.RESUME_TIME_CHANGED,
            EventKind.LOT_TIMER_CHANGED,
            EventKind.RESUME_LOBBY_OPENED,
            EventKind.MAIN_DONE,
            EventKind.NOMINATING_OPENED,
            EventKind.PICKS_SUBMITTED,
            EventKind.ROUND_STARTED,
            EventKind.FLAG_ASSIGNED,
            EventKind.FLAG_WAIVED,
            EventKind.AUCTION_ENDED)) {
      CATEGORY.put(k, Filter.ADMIN);
    }

    for (EventKind k :
        List.of(
            EventKind.RTM_OFFERED,
            EventKind.RTM_INVOKED,
            EventKind.RTM_PASSED,
            EventKind.RTM_RAISED,
            EventKind.RTM_HELD,
            EventKind.RTM_MATCHED,
            EventKind.RTM_DECLINED,
            EventKind.RTM_REVERSED)) {
      CATEGORY.put(k, Filter.RTM);
    }
    for (EventKind k :
        List.of(EventKind.RETENTION_SAVED, EventKind.RETENTION_CLOSED, EventKind.POOL_SHORT)) {
      CATEGORY.put(k, Filter.ADMIN);
    }

    DETAIL.put(EventKind.RTM_OFFERED, List.of("amount", "winner"));
    DETAIL.put(EventKind.RTM_PASSED, List.of("timeout"));
    DETAIL.put(EventKind.RTM_RAISED, List.of("amount"));
    DETAIL.put(EventKind.RTM_HELD, List.of("amount", "timeout"));
    DETAIL.put(EventKind.RTM_MATCHED, List.of("amount"));
    DETAIL.put(EventKind.RTM_DECLINED, List.of("amount", "timeout"));
    DETAIL.put(EventKind.RTM_REVERSED, List.of("amount"));
    DETAIL.put(EventKind.RETENTION_SAVED, List.of("players"));
    PRIVATE.put(EventKind.RETENTION_SAVED, List.of("players"));
    DETAIL.put(EventKind.RETENTION_CLOSED, List.of("early"));
    DETAIL.put(EventKind.POOL_SHORT, List.of("reason"));
    DETAIL.put(EventKind.BID_ACCEPTED, List.of("amount"));
    DETAIL.put(EventKind.LOT_SOLD, List.of("amount"));
    DETAIL.put(EventKind.LIFELINE_SPENT, List.of("type"));
    DETAIL.put(EventKind.LIFELINE_REFUNDED, List.of("type"));
    DETAIL.put(EventKind.SCHEDULED, List.of("startsAt", "mode", "closeAt"));
    DETAIL.put(EventKind.RESCHEDULED, List.of("from", "to"));
    DETAIL.put(EventKind.START_REFUSED, List.of("reason"));
    DETAIL.put(EventKind.PAUSED, List.of("heldMs", "gap"));
    DETAIL.put(EventKind.LOT_REOPENED, List.of("reason", "newLot", "amount"));
    DETAIL.put(EventKind.ADJOURNED, List.of("resumeAt", "heldMs"));
    DETAIL.put(EventKind.RESUME_TIME_CHANGED, List.of("from", "to"));
    DETAIL.put(EventKind.LOT_TIMER_CHANGED, List.of("from", "to"));
    DETAIL.put(EventKind.RESUME_LOBBY_OPENED, List.of("liveAt"));
    DETAIL.put(EventKind.MAIN_DONE, List.of("pool"));
    DETAIL.put(EventKind.ROUND_STARTED, List.of("order"));
    DETAIL.put(EventKind.FLAG_ASSIGNED, List.of("amount"));
    DETAIL.put(EventKind.FLAG_WAIVED, List.of("reason"));
    DETAIL.put(EventKind.PICKS_SUBMITTED, List.of("lots"));
    PRIVATE.put(EventKind.PICKS_SUBMITTED, List.of("lots"));
  }

  /**
   * The event kinds a filter lists, as wire values; the rtm filter lists the right-to-match kinds.
   * The short-pool warning is the Commissioner's, so a manager's list leaves it out.
   */
  static List<String> kinds(Filter filter, boolean commissioner) {
    return Arrays.stream(EventKind.values())
        .filter(CATEGORY::containsKey)
        .filter(k -> commissioner || k != EventKind.POOL_SHORT)
        .filter(k -> filter == Filter.ALL || CATEGORY.get(k) == filter)
        .map(EventKind::value)
        .toList();
  }

  private static String playerOf(AuctionEvent e, AuctionState state) {
    Integer lot = e.lot();
    return lot != null && lot >= 1 && lot <= state.lots().size()
        ? state.lots().get(lot - 1).name()
        : null;
  }

  /** {@code viewerFranchise} is the franchise reading the log, or null if it has none. */
  static AuditEntryDto entry(AuctionEvent e, AuctionState state, UUID viewerFranchise) {
    return entry(e, state, viewerFranchise, false);
  }

  static AuditEntryDto entry(
      AuctionEvent e, AuctionState state, UUID viewerFranchise, boolean commissioner) {
    Filter category = CATEGORY.get(e.kind());
    boolean lifeline = category == Filter.LIFELINES;
    boolean own = AuctionViews.isOwn(e, viewerFranchise);
    Map<String, Object> detail = new LinkedHashMap<>();
    for (String key : DETAIL.getOrDefault(e.kind(), List.of())) {
      if (!own && PRIVATE.getOrDefault(e.kind(), List.of()).contains(key)) {
        continue;
      }
      if (e.payload().containsKey(key)) {
        detail.put(key, e.payload().get(key));
      }
    }
    return new AuditEntryDto(
        e.seq(),
        e.at(),
        category == null ? "other" : category.value(),
        e.kind().value(),
        lifeline || AuctionViews.hidesFranchise(e, state, viewerFranchise, commissioner)
            ? null
            : e.franchiseId(),
        e.lot(),
        lifeline ? null : playerOf(e, state),
        detail);
  }
}
