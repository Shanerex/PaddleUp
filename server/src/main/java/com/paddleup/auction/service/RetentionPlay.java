package com.paddleup.auction.service;

import com.paddleup.auction.model.AuctionEvent;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Control;
import com.paddleup.auction.model.Decision;
import com.paddleup.auction.model.Events;
import com.paddleup.auction.model.Phase;
import com.paddleup.auction.model.Reason;
import com.paddleup.auction.model.Retained;
import com.paddleup.auction.model.RetentionPicks;
import com.paddleup.auction.model.RetentionSnapshot;
import com.paddleup.auction.model.RetentionWindow;
import com.paddleup.auction.util.RetentionRules;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;

/**
 * The retention window as pure decisions on the state: saving a franchise's picks, and closing the
 * window (at the close instant or early). A rejection writes no event. The pool check a close needs
 * is passed in, since the rules read no room.
 */
final class RetentionPlay {

  private RetentionPlay() {}

  /** A franchise's picks replace its saved selection; allowed only while the window is open. */
  static Decision decidePicks(AuctionState s, RetentionPicks p, Instant now) {
    if (s.phase() != Phase.SCHEDULED
        || !s.retentionOpen()
        || !now.isBefore(s.retention().closeAt())) {
      return new Decision.Rejected(Reason.RETENTION_CLOSED);
    }
    if (p.franchiseId() == null) {
      return new Decision.Rejected(Reason.NOT_A_FRANCHISE);
    }
    Optional<String> refusal =
        RetentionRules.check(s.retention().snapshot(), p.franchiseId(), p.players());
    if (refusal.isPresent()) {
      return new Decision.Rejected(refusal.get());
    }
    return new Decision.Accepted(
        List.of(
            Events.retentionSaved(
                s.lastSeq() + 1, now, p.franchiseId(), p.actor(), p.intentId(), p.players())));
  }

  /** True when the window is open and its close instant has passed. */
  static boolean due(AuctionState s, Instant now) {
    return s.phase() == Phase.SCHEDULED
        && s.retentionOpen()
        && !now.isBefore(s.retention().closeAt());
  }

  /** The Commissioner closes the window early. */
  static Decision decideClose(
      AuctionState s,
      Control c,
      Instant now,
      Function<Map<UUID, UUID>, Optional<String>> poolRefusal) {
    if (s.phase() != Phase.SCHEDULED || !s.retentionOpen()) {
      return new Decision.Rejected(Reason.RETENTION_CLOSED);
    }
    return new Decision.Accepted(close(s, now, c.actor(), c.intentId(), poolRefusal));
  }

  /**
   * The events that close the window: {@code retention_closed}, and {@code pool_short} after it
   * when the pool left cannot fill every squad. {@code actor} and {@code intentId} are null when
   * the close instant passed.
   */
  static List<AuctionEvent> close(
      AuctionState s,
      Instant now,
      UUID actor,
      UUID intentId,
      Function<Map<UUID, UUID>, Optional<String>> poolRefusal) {
    RetentionWindow w = s.retention();
    RetentionSnapshot snapshot = w.snapshot();
    Map<UUID, List<Retained>> applied = new TreeMap<>();
    Map<UUID, Integer> cards = new TreeMap<>();
    Set<UUID> kept = new HashSet<>();
    Map<UUID, UUID> keptBy = new LinkedHashMap<>();
    for (UUID franchise : snapshot.franchises()) {
      List<UUID> picks = w.picks().getOrDefault(franchise, List.of());
      if (RetentionRules.check(snapshot, franchise, picks).isPresent()) {
        picks = List.of();
      }
      List<Retained> list = new ArrayList<>();
      for (int i = 0; i < picks.size(); i++) {
        list.add(new Retained(picks.get(i), RetentionRules.price(snapshot, picks, i).orElse(0L)));
        kept.add(picks.get(i));
        keptBy.put(picks.get(i), franchise);
      }
      if (!list.isEmpty()) {
        applied.put(franchise, list);
      }
      cards.put(franchise, Math.max(0, snapshot.maxRetentions() - list.size()));
    }
    Map<UUID, UUID> prev = new LinkedHashMap<>();
    for (RetentionSnapshot.Player p : snapshot.players()) {
      if (!kept.contains(p.id())) {
        prev.put(p.id(), p.franchiseId());
      }
    }
    long seq = s.lastSeq() + 1;
    List<AuctionEvent> events = new ArrayList<>();
    events.add(Events.retentionClosed(seq, now, actor, intentId, applied, cards, prev));
    poolRefusal
        .apply(keptBy)
        .ifPresent(reason -> events.add(Events.poolShort(seq + 1, now, reason)));
    return events;
  }
}
