package com.paddleup.auction.service;

import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Decision;
import com.paddleup.auction.model.Events;
import com.paddleup.auction.model.Fix;
import com.paddleup.auction.model.Lot;
import com.paddleup.auction.model.Phase;
import com.paddleup.auction.model.Reason;
import com.paddleup.auction.model.SquadEntry;
import com.paddleup.auction.model.SquadRules;
import com.paddleup.auction.util.ReasonText;
import com.paddleup.auction.util.SquadReserve;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * What the auction summary and the Commissioner's fixes mean (FR-52), as pure functions of the
 * ended state and the frozen {@link SquadRules}. A franchise is flagged when its squad is below the
 * squad minimum or a role minimum; roles come from the room's pack and are never named here. The
 * flag is open until a fix is logged: an assigned player that meets the minimums, or a waiver. A
 * refusal writes no event.
 */
final class SummaryRules {

  private SummaryRules() {}

  /** A role minimum a franchise does not meet. */
  record Need(String role, int have, int min) {}

  /** What a franchise lacks: players for the squad minimum, and role minimums not met. */
  record Gaps(int squadShort, List<Need> roles) {
    boolean empty() {
      return squadShort == 0 && roles.isEmpty();
    }
  }

  static Gaps gaps(AuctionState s, UUID franchise) {
    SquadRules rules = s.squadRules();
    if (rules == null) {
      return new Gaps(0, List.of());
    }
    List<Lot> held = held(s, franchise);
    List<Need> roles = new ArrayList<>();
    rules
        .roleMinimums()
        .forEach(
            (role, min) -> {
              int have = (int) held.stream().filter(l -> role.equals(l.role())).count();
              if (have < min) {
                roles.add(new Need(role, have, min));
              }
            });
    return new Gaps(Math.max(0, rules.min() - held.size()), roles);
  }

  /** True when the franchise has an unmet minimum that nobody has waived. */
  static boolean open(AuctionState s, UUID franchise) {
    return s.purses().containsKey(franchise)
        && !s.waivers().containsKey(franchise)
        && !gaps(s, franchise).empty();
  }

  /**
   * True when {@code lot} fills a gap: its role is a role the franchise is short of or, when no
   * role minimum is missed, any player helps the squad minimum.
   */
  static boolean fills(AuctionState s, UUID franchise, Lot lot) {
    Gaps gaps = gaps(s, franchise);
    if (!gaps.roles().isEmpty()) {
      return gaps.roles().stream().anyMatch(n -> n.role().equals(lot.role()));
    }
    return gaps.squadShort() > 0;
  }

  /**
   * Why the franchise cannot take {@code lot} at base price: {@code purse}, {@code squad_full} or
   * {@code quota}; null when it can.
   */
  static String blocked(AuctionState s, UUID franchise, Lot lot) {
    if (s.purses().getOrDefault(franchise, 0L) < lot.basePrice()) {
      return Reason.PURSE;
    }
    List<Lot> held = held(s, franchise);
    SquadRules rules = s.squadRules();
    if (rules == null) {
      return null;
    }
    if (held.size() >= rules.max()) {
      return Reason.SQUAD_FULL;
    }
    for (SquadRules.Quota quota : rules.quotas()) {
      if (lot.tags().contains(quota.tag()) && SquadReserve.placesLeft(quota, held) <= 0) {
        return Reason.QUOTA;
      }
    }
    return null;
  }

  static Decision decide(AuctionState s, Fix fix, Instant now) {
    if (s.phase() != Phase.ENDED) {
      return new Decision.PhaseError(Reason.NOT_ENDED);
    }
    return switch (fix.action()) {
      case ASSIGN -> assign(s, fix, now);
      case WAIVE -> waive(s, fix, now);
    };
  }

  private static Decision assign(AuctionState s, Fix fix, Instant now) {
    if (fix.franchiseId() == null || !s.purses().containsKey(fix.franchiseId())) {
      return new Decision.Rejected(Reason.NOT_A_FRANCHISE);
    }
    if (!open(s, fix.franchiseId())) {
      return new Decision.Rejected(Reason.NOT_FLAGGED);
    }
    int no = fix.lot();
    if (no < 1 || no > s.lots().size() || !s.unsold().contains(no)) {
      return new Decision.Rejected(Reason.NOT_UNSOLD);
    }
    Lot lot = s.lots().get(no - 1);
    if (!fills(s, fix.franchiseId(), lot)) {
      return new Decision.Rejected(Reason.NOT_FIT);
    }
    String blocked = blocked(s, fix.franchiseId(), lot);
    if (blocked != null) {
      return new Decision.Rejected(blocked);
    }
    return new Decision.Accepted(
        List.of(
            Events.flagAssigned(
                s.lastSeq() + 1,
                now,
                fix.franchiseId(),
                no,
                lot.basePrice(),
                fix.actor(),
                fix.intentId())));
  }

  private static Decision waive(AuctionState s, Fix fix, Instant now) {
    if (ReasonText.oversized(fix.reason())) {
      return new Decision.Rejected(Reason.REASON_TOO_LONG);
    }
    String reason = ReasonText.sanitise(fix.reason());
    if (ReasonText.overCap(reason)) {
      return new Decision.Rejected(Reason.REASON_TOO_LONG);
    }
    if (reason.isEmpty()) {
      return new Decision.Rejected(Reason.REASON_REQUIRED);
    }
    if (fix.franchiseId() == null || !s.purses().containsKey(fix.franchiseId())) {
      return new Decision.Rejected(Reason.NOT_A_FRANCHISE);
    }
    if (!open(s, fix.franchiseId())) {
      return new Decision.Rejected(Reason.NOT_FLAGGED);
    }
    return new Decision.Accepted(
        List.of(
            Events.flagWaived(
                s.lastSeq() + 1, now, fix.franchiseId(), reason, fix.actor(), fix.intentId())));
  }

  private static List<Lot> held(AuctionState s, UUID franchise) {
    return s.squads().getOrDefault(franchise, List.of()).stream()
        .map(SquadEntry::lot)
        .map(no -> s.lots().get(no - 1))
        .toList();
  }
}
