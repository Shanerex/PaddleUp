package com.paddleup.auction.model;

import java.util.Collections;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The right-to-match rules frozen into the go-live event: the three step timers, each franchise's
 * cards and its retentions used per tag, the tag limits, and the franchise each pool player came
 * from. Cards and {@code matchedLots} change as lots are matched and re-opened; the rest is fixed.
 * Null on the state when the auction has no retention (a Fresh schedule or an older log).
 */
public record RtmSetup(
    int invokeSeconds,
    int raiseSeconds,
    int matchSeconds,
    Map<UUID, Integer> cards,
    Map<UUID, Map<String, Integer>> tagUsed,
    Map<String, Integer> tagLimits,
    Map<UUID, UUID> prevFranchise,
    Set<Integer> matchedLots) {

  public RtmSetup {
    cards = Collections.unmodifiableMap(new TreeMap<>(cards));
    var used = new TreeMap<UUID, Map<String, Integer>>();
    tagUsed.forEach((k, v) -> used.put(k, Collections.unmodifiableMap(new TreeMap<>(v))));
    tagUsed = Collections.unmodifiableMap(used);
    tagLimits = Collections.unmodifiableMap(new TreeMap<>(tagLimits));
    prevFranchise = Collections.unmodifiableMap(new TreeMap<>(prevFranchise));
    matchedLots = Collections.unmodifiableSet(new HashSet<>(matchedLots));
  }

  public RtmSetup withCardChange(UUID franchise, int delta) {
    var next = new TreeMap<>(cards);
    next.merge(franchise, delta, Integer::sum);
    return new RtmSetup(
        invokeSeconds,
        raiseSeconds,
        matchSeconds,
        next,
        tagUsed,
        tagLimits,
        prevFranchise,
        matchedLots);
  }

  /**
   * Moves the franchise's per-tag count by {@code delta} for each of {@code tags} that has a limit:
   * a match counts toward the limit like a retention, and a reversal gives it back.
   */
  public RtmSetup withTagUsed(UUID franchise, java.util.List<String> tags, int delta) {
    var next = new TreeMap<UUID, Map<String, Integer>>();
    tagUsed.forEach((k, v) -> next.put(k, new TreeMap<>(v)));
    Map<String, Integer> perTag = next.computeIfAbsent(franchise, k -> new TreeMap<>());
    for (String tag : tags) {
      if (tagLimits.containsKey(tag)) {
        perTag.merge(tag, delta, (a, b) -> Math.max(0, a + b));
      }
    }
    return new RtmSetup(
        invokeSeconds,
        raiseSeconds,
        matchSeconds,
        cards,
        next,
        tagLimits,
        prevFranchise,
        matchedLots);
  }

  public RtmSetup withMatched(int lot, boolean matched) {
    var next = new HashSet<>(matchedLots);
    if (matched) {
      next.add(lot);
    } else {
      next.remove(lot);
    }
    return new RtmSetup(
        invokeSeconds, raiseSeconds, matchSeconds, cards, tagUsed, tagLimits, prevFranchise, next);
  }

  public int cardsOf(UUID franchise) {
    return cards.getOrDefault(franchise, 0);
  }
}
