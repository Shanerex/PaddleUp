package com.paddleup.auction.service;

import com.paddleup.auction.model.AuctionEvent;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Decision;
import com.paddleup.auction.model.Events;
import com.paddleup.auction.model.Intent;
import com.paddleup.auction.model.Lot;
import com.paddleup.auction.model.Reason;
import com.paddleup.auction.model.Rtm;
import com.paddleup.auction.model.RtmSetup;
import com.paddleup.auction.util.Ladder;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The right to match at the hammer, as pure functions of the state, the intent and the server's
 * clock. A previous franchise is offered the lot when it holds a card, has tag room, can pay the
 * winning price and passes the same bid guards as any bidder would; it then invokes or passes, the
 * winner raises or holds once, and the previous franchise matches or declines. Every step has its
 * own timer, and a timeout is the quiet choice (pass, hold, decline). Nothing here reads a clock, a
 * room or the database.
 */
final class RtmRules {

  private RtmRules() {}

  /**
   * The franchise that may be offered the open lot at its hammer, or empty. The open lot must have
   * a leader and be in the main round; the lot's player must come from a previous squad other than
   * the winner's, whose franchise is still in the auction.
   */
  static Optional<UUID> eligible(AuctionState s, List<BidGuard> guards) {
    RtmSetup setup = s.rtmSetup();
    Lot lot = s.lot();
    if (setup == null
        || lot == null
        || s.leader() == null
        || !AuctionState.MAIN.equals(s.round())) {
      return Optional.empty();
    }
    UUID prev = setup.prevFranchise().get(lot.playerId());
    if (prev == null
        || prev.equals(s.leader())
        || !s.purses().containsKey(prev)
        || setup.cardsOf(prev) < 1) {
      return Optional.empty();
    }
    for (String tag : lot.tags()) {
      Integer limit = setup.tagLimits().get(tag);
      int used = setup.tagUsed().getOrDefault(prev, java.util.Map.of()).getOrDefault(tag, 0);
      if (limit != null && used >= limit) {
        return Optional.empty();
      }
    }
    // The guards include the purse (PurseGuard), so no separate purse check is needed here.
    if (refusal(s, prev, s.currentBid(), guards).isPresent()) {
      return Optional.empty();
    }
    return Optional.of(prev);
  }

  /** The first guard that refuses {@code franchise} holding the open lot at {@code amount}. */
  private static Optional<String> refusal(
      AuctionState s, UUID franchise, long amount, List<BidGuard> guards) {
    for (BidGuard guard : guards) {
      Optional<String> refused = guard.check(s, franchise, amount);
      if (refused.isPresent()) {
        return refused;
      }
    }
    return Optional.empty();
  }

  /**
   * What the hammer does on the open lot's leader: offer the right to match when the previous
   * franchise is eligible, else sell as before.
   */
  static List<AuctionEvent> hammer(AuctionState s, Instant now, List<BidGuard> guards) {
    long seq = s.lastSeq() + 1;
    Optional<UUID> prev = eligible(s, guards);
    if (prev.isPresent()) {
      return List.of(
          Events.rtmOffered(
              seq,
              now,
              s.currentLot(),
              prev.get(),
              s.leader(),
              s.currentBid(),
              now.plus(Duration.ofSeconds(s.rtmSetup().invokeSeconds()))));
    }
    return List.of(Events.lotSold(seq, now, s.currentLot(), s.leader(), s.currentBid()));
  }

  /** The events when the open step's timer expires: pass, hold or decline. */
  static List<AuctionEvent> timeout(AuctionState s, Instant now) {
    Rtm rtm = s.rtm();
    long seq = s.lastSeq() + 1;
    int lot = s.currentLot();
    return switch (rtm.step()) {
      case Rtm.OFFER ->
          List.of(
              Events.rtmPassed(seq, now, lot, rtm.rtmFranchise(), null, null, true),
              Events.lotSold(seq + 1, now, lot, s.leader(), s.currentBid()));
      case Rtm.RAISE ->
          List.of(
              Events.rtmHeld(
                  seq,
                  now,
                  lot,
                  s.leader(),
                  null,
                  null,
                  s.currentBid(),
                  true,
                  matchDeadline(s, now)));
      default ->
          List.of(
              Events.rtmDeclined(
                  seq, now, lot, rtm.rtmFranchise(), null, null, s.currentBid(), true),
              Events.lotSold(seq + 1, now, lot, s.leader(), s.currentBid()));
    };
  }

  private static Instant matchDeadline(AuctionState s, Instant now) {
    return now.plus(Duration.ofSeconds(s.rtmSetup().matchSeconds()));
  }

  /** The seconds the open step gets, for a fresh timer after a restart. */
  static int stepSeconds(AuctionState s) {
    return switch (s.rtm().step()) {
      case Rtm.OFFER -> s.rtmSetup().invokeSeconds();
      case Rtm.RAISE -> s.rtmSetup().raiseSeconds();
      default -> s.rtmSetup().matchSeconds();
    };
  }

  /** A right-to-match decision by a franchise. The common lot and phase checks have passed. */
  static Decision decide(AuctionState s, Intent intent, Instant now, List<BidGuard> guards) {
    Rtm rtm = s.rtm();
    if (rtm == null) {
      return new Decision.Rejected(Reason.NO_RTM);
    }
    UUID who = intent.franchiseId();
    if (who == null || !s.purses().containsKey(who)) {
      return new Decision.Rejected(Reason.NOT_A_FRANCHISE);
    }
    boolean winnerStep =
        intent.kind() == Intent.Kind.RTM_RAISE || intent.kind() == Intent.Kind.RTM_HOLD;
    UUID owner = winnerStep ? s.leader() : rtm.rtmFranchise();
    if (!who.equals(owner)) {
      return new Decision.Rejected(Reason.NOT_YOUR_TURN);
    }
    String step =
        switch (intent.kind()) {
          case RTM_INVOKE, RTM_PASS -> Rtm.OFFER;
          case RTM_RAISE, RTM_HOLD -> Rtm.RAISE;
          default -> Rtm.MATCH;
        };
    if (!step.equals(rtm.step())) {
      return new Decision.Rejected(Reason.WRONG_STEP);
    }
    long seq = s.lastSeq() + 1;
    int lot = s.currentLot();
    long standing = s.currentBid();
    return switch (intent.kind()) {
      case RTM_INVOKE ->
          accept(
              Events.rtmInvoked(
                  seq,
                  now,
                  lot,
                  who,
                  intent.actor(),
                  intent.intentId(),
                  now.plus(Duration.ofSeconds(s.rtmSetup().raiseSeconds()))));
      case RTM_PASS ->
          accept(
              Events.rtmPassed(seq, now, lot, who, intent.actor(), intent.intentId(), false),
              Events.lotSold(seq + 1, now, lot, s.leader(), standing));
      case RTM_HOLD ->
          accept(
              Events.rtmHeld(
                  seq,
                  now,
                  lot,
                  who,
                  intent.actor(),
                  intent.intentId(),
                  standing,
                  false,
                  matchDeadline(s, now)));
      case RTM_RAISE -> raise(s, intent, now, guards, seq);
      case RTM_MATCH -> match(s, intent, now, guards, seq);
      default ->
          accept(
              Events.rtmDeclined(
                  seq, now, lot, who, intent.actor(), intent.intentId(), standing, false),
              Events.lotSold(seq + 1, now, lot, s.leader(), standing));
    };
  }

  private static Decision raise(
      AuctionState s, Intent intent, Instant now, List<BidGuard> guards, long seq) {
    long next = Ladder.required(s.ladder(), s.lot().basePrice(), s.currentBid());
    if (intent.amount() < next) {
      return new Decision.Rejected(Reason.RAISE_TOO_LOW);
    }
    Optional<String> refused = refusal(s, intent.franchiseId(), intent.amount(), guards);
    if (refused.isPresent()) {
      return new Decision.Rejected(refused.get());
    }
    return accept(
        Events.rtmRaised(
            seq,
            now,
            s.currentLot(),
            intent.franchiseId(),
            intent.actor(),
            intent.intentId(),
            intent.amount(),
            matchDeadline(s, now)));
  }

  /** The previous franchise must still be able to pay the standing amount and hold the lot. */
  private static Decision match(
      AuctionState s, Intent intent, Instant now, List<BidGuard> guards, long seq) {
    long standing = s.currentBid();
    Optional<String> refused = refusal(s, intent.franchiseId(), standing, guards);
    if (refused.isPresent()) {
      return new Decision.Rejected(refused.get());
    }
    return accept(
        Events.rtmMatched(
            seq,
            now,
            s.currentLot(),
            intent.franchiseId(),
            intent.actor(),
            intent.intentId(),
            standing),
        Events.lotSold(seq + 1, now, s.currentLot(), intent.franchiseId(), standing));
  }

  private static Decision accept(AuctionEvent... events) {
    return new Decision.Accepted(List.of(events));
  }
}
