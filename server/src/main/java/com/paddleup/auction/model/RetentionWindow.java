package com.paddleup.auction.model;

import java.time.Instant;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The retention window of a Continue schedule, as the event log built it. {@code picks} are each
 * franchise's saved selection (player ids in pick order) while the window is {@code open}. At close
 * {@code applied} holds what each franchise kept and at what cost, {@code cards} the right-to-match
 * cards each franchise holds, and {@code prevFranchise} the franchise each unretained
 * previous-squad player came from (the one that may match it). {@code poolShort} is the reason the
 * pool is too small after close, or null.
 */
public record RetentionWindow(
    Instant closeAt,
    boolean open,
    RetentionSnapshot snapshot,
    Map<UUID, List<UUID>> picks,
    Map<UUID, List<Retained>> applied,
    Map<UUID, Integer> cards,
    Map<UUID, UUID> prevFranchise,
    String poolShort) {

  public RetentionWindow {
    picks = copyLists(picks);
    applied = copyLists(applied);
    cards = Collections.unmodifiableMap(new TreeMap<>(cards));
    prevFranchise = Collections.unmodifiableMap(new TreeMap<>(prevFranchise));
  }

  private static <T> Map<UUID, List<T>> copyLists(Map<UUID, List<T>> in) {
    var out = new TreeMap<UUID, List<T>>();
    in.forEach((k, v) -> out.put(k, List.copyOf(v)));
    return Collections.unmodifiableMap(out);
  }

  public static RetentionWindow opened(Instant closeAt, RetentionSnapshot snapshot) {
    return new RetentionWindow(
        closeAt, true, snapshot, Map.of(), Map.of(), Map.of(), Map.of(), null);
  }

  public RetentionWindow withPicks(UUID franchise, List<UUID> players) {
    var next = new LinkedHashMap<>(picks);
    next.put(franchise, players);
    return new RetentionWindow(
        closeAt, open, snapshot, next, applied, cards, prevFranchise, poolShort);
  }

  public RetentionWindow closed(
      Map<UUID, List<Retained>> applied, Map<UUID, Integer> cards, Map<UUID, UUID> prev) {
    return new RetentionWindow(closeAt, false, snapshot, picks, applied, cards, prev, poolShort);
  }

  public RetentionWindow withPoolShort(String reason) {
    return new RetentionWindow(
        closeAt, open, snapshot, picks, applied, cards, prevFranchise, reason);
  }
}
