package com.paddleup.auction.util;

import com.paddleup.auction.model.Reason;
import com.paddleup.auction.model.RetentionSnapshot;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * What a retention pick costs and which picks are allowed, as pure functions of the frozen
 * snapshot. A slab price is the next price of the pick's slab tag, by pick order within that tag; a
 * custom cost is the Commissioner's per-player cost. Tags, limits and prices come from the room's
 * pack and config; nothing here names one.
 */
public final class RetentionRules {

  private RetentionRules() {}

  /** Retentions used and allowed for one tag. */
  public record TagUse(String tag, int used, int limit) {}

  /** A pick and what it costs. */
  public record Pick(UUID playerId, long cost) {}

  /**
   * One franchise's standing in the window, all computed here so no client does the arithmetic:
   * {@code used} of {@code maxRetentions}, per-tag use, the summed cost, the purse after it, and
   * the right-to-match cards that remain (0 for a franchise with no previous squad).
   */
  public record Summary(
      UUID franchiseId,
      boolean hasPrevious,
      int maxRetentions,
      int used,
      List<TagUse> tags,
      long cost,
      long purseAfter,
      int cards,
      List<Pick> picks) {}

  /** True when the franchise holds a previous squad in the snapshot. */
  public static boolean hasPrevious(RetentionSnapshot s, UUID franchise) {
    return franchise != null
        && s.players().stream().anyMatch(p -> franchise.equals(p.franchiseId()));
  }

  /** The cost of pick {@code index} among {@code picks}, or empty when no price covers it. */
  public static Optional<Long> price(RetentionSnapshot s, List<UUID> picks, int index) {
    Optional<RetentionSnapshot.Player> player = s.player(picks.get(index));
    if (player.isEmpty()) {
      return Optional.empty();
    }
    if (s.custom()) {
      return Optional.ofNullable(player.get().customCost());
    }
    Optional<RetentionSnapshot.Slab> slab = slabOf(s, player.get());
    if (slab.isEmpty()) {
      return Optional.empty();
    }
    int before = 0;
    for (int i = 0; i < index; i++) {
      Optional<RetentionSnapshot.Player> earlier = s.player(picks.get(i));
      if (earlier.isPresent()
          && slabOf(s, earlier.get()).map(x -> x.tag().equals(slab.get().tag())).orElse(false)) {
        before++;
      }
    }
    List<Long> prices = slab.get().prices();
    return before < prices.size() ? Optional.of(prices.get(before)) : Optional.empty();
  }

  /** The first slab whose tag the player carries. */
  private static Optional<RetentionSnapshot.Slab> slabOf(
      RetentionSnapshot s, RetentionSnapshot.Player player) {
    return s.slabs().stream().filter(x -> player.tags().contains(x.tag())).findFirst();
  }

  /**
   * The first reason {@code picks} are not allowed for {@code franchise}, or empty when they are: a
   * franchise with no previous squad, more picks than the limit (checked first, before any player
   * lookup), a player that is not its own, a player picked twice, more of a tag than its limit, a
   * pick with no cost, or picks that cost more than the purse.
   */
  public static Optional<String> check(RetentionSnapshot s, UUID franchise, List<UUID> picks) {
    if (!hasPrevious(s, franchise)) {
      return Optional.of(Reason.NO_PREVIOUS_SQUAD);
    }
    // The size first: it bounds the per-pick work below to what the limit allows.
    if (picks.size() > s.maxRetentions()) {
      return Optional.of(Reason.RETENTION_LIMIT);
    }
    Set<UUID> seen = new HashSet<>();
    for (UUID id : picks) {
      Optional<RetentionSnapshot.Player> player = s.player(id);
      if (player.isEmpty() || !franchise.equals(player.get().franchiseId())) {
        return Optional.of(Reason.NOT_OWN_PLAYER);
      }
      if (!seen.add(id)) {
        return Optional.of(Reason.DUPLICATE_PICK);
      }
    }
    for (TagUse use : tagUse(s, picks)) {
      if (use.used() > use.limit()) {
        return Optional.of(Reason.TAG_LIMIT);
      }
    }
    long cost = 0;
    for (int i = 0; i < picks.size(); i++) {
      Optional<Long> price = price(s, picks, i);
      if (price.isEmpty()) {
        return Optional.of(Reason.NO_COST);
      }
      cost += price.get();
    }
    return cost > s.purse() ? Optional.of(Reason.PURSE) : Optional.empty();
  }

  private static List<TagUse> tagUse(RetentionSnapshot s, List<UUID> picks) {
    List<TagUse> out = new ArrayList<>();
    s.tagLimits()
        .forEach(
            (tag, limit) -> {
              int used = 0;
              for (UUID id : picks) {
                if (s.player(id).map(p -> p.tags().contains(tag)).orElse(false)) {
                  used++;
                }
              }
              out.add(new TagUse(tag, used, limit));
            });
    return out;
  }

  /** The window standing of {@code franchise} if it keeps {@code picks}. */
  public static Summary summary(RetentionSnapshot s, UUID franchise, List<UUID> picks) {
    boolean has = hasPrevious(s, franchise);
    List<Pick> list = new ArrayList<>();
    long cost = 0;
    for (int i = 0; i < picks.size(); i++) {
      long c = price(s, picks, i).orElse(0L);
      cost += c;
      list.add(new Pick(picks.get(i), c));
    }
    int used = has ? picks.size() : 0;
    return new Summary(
        franchise,
        has,
        has ? s.maxRetentions() : 0,
        used,
        has ? tagUse(s, picks) : List.of(),
        cost,
        s.purse() - cost,
        has ? Math.max(0, s.maxRetentions() - used) : 0,
        list);
  }
}
