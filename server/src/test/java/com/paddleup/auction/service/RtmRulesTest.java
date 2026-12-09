package com.paddleup.auction.service;

import static com.paddleup.auction.service.RetentionFixtures.A;
import static com.paddleup.auction.service.RetentionFixtures.B;
import static com.paddleup.auction.service.RetentionFixtures.C;
import static com.paddleup.auction.service.RetentionFixtures.GUARDS;
import static com.paddleup.auction.service.RetentionFixtures.PC2;
import static com.paddleup.auction.service.RetentionFixtures.T0;
import static com.paddleup.auction.service.RetentionFixtures.USER_A;
import static com.paddleup.auction.service.RetentionFixtures.USER_B;
import static com.paddleup.auction.service.RetentionFixtures.USER_C;
import static com.paddleup.auction.service.RetentionFixtures.live;
import static com.paddleup.auction.service.RetentionFixtures.wonByB;
import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.auction.model.AuctionEvent;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Decision;
import com.paddleup.auction.model.EventKind;
import com.paddleup.auction.model.Intent;
import com.paddleup.auction.model.Reason;
import com.paddleup.auction.model.Rtm;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** AC-7 to AC-12, AC-14, AC-16: eligibility, each step, the timers and the replay of the log. */
class RtmRulesTest {

  /** B won lot 1 (A's former player) at 20; the hammer falls 10 s after the bid at 7213 s. */
  private static final Instant HAMMER = T0.plusSeconds(7213);

  private static AuctionState hammered(long purseA, int cardsA, int cappedUsedA) {
    AuctionState s = wonByB(live(purseA, cardsA, cappedUsedA), 20);
    return apply(s, TimerRules.due(s, HAMMER, Duration.ofMinutes(2), GUARDS));
  }

  private static AuctionState apply(AuctionState s, List<AuctionEvent> events) {
    return AuctionReducer.replay(s, events);
  }

  private static Decision decide(
      AuctionState s, Intent.Kind kind, UUID franchise, UUID user, long amount, Instant now) {
    return IntentRules.decide(
        s, Intent.rtm(kind, UUID.randomUUID(), user, franchise, 1, amount), now, GUARDS);
  }

  private static AuctionState accept(AuctionState s, Decision d) {
    assertThat(d).as("decision").isInstanceOf(Decision.Accepted.class);
    return apply(s, ((Decision.Accepted) d).events());
  }

  private static void assertRejected(Decision d, String reason) {
    assertThat(d).isEqualTo(new Decision.Rejected(reason));
  }

  // ---- AC-7, AC-8: who is offered ----

  @Test
  void theHammerOffersTheLotToThePreviousFranchiseInsteadOfSellingIt() {
    AuctionState s = hammered(940, 1, 1);

    assertThat(s.rtm()).isEqualTo(new Rtm(Rtm.OFFER, A, 20));
    assertThat(s.lotOpen()).isTrue();
    assertThat(s.leader()).isEqualTo(B);
    assertThat(s.currentBid()).isEqualTo(20);
    assertThat(s.deadline()).isEqualTo(HAMMER.plusSeconds(30));
    assertThat(s.squads().get(B)).isEmpty();
    assertThat(s.purses().get(B)).isEqualTo(1000);
  }

  @Test
  void withoutACardOrAFreeTagSlotOrPurseOrAPassingGuardTheLotJustSells() {
    // No card left.
    assertThat(hammered(940, 0, 1).rtm()).isNull();
    assertThat(hammered(940, 0, 1).squads().get(B)).hasSize(1);
    // Both "cap" slots used: PC2 is a "cap" player.
    assertThat(hammered(940, 1, 2).rtm()).isNull();
    // A purse below the winning price.
    assertThat(hammered(19, 1, 1).rtm()).isNull();
    assertThat(RtmRules.eligible(wonByB(live(940, 1, 1), 20), GUARDS)).contains(A);
    // A guard that refuses the previous franchise keeps the offer off.
    BidGuard refuseA =
        new BidGuard() {
          @Override
          public Optional<com.paddleup.auction.model.BidLock> limit(AuctionState state, UUID f) {
            return f.equals(A)
                ? Optional.of(
                    com.paddleup.auction.model.BidLock.any(Reason.SQUAD_FULL, null, null, null))
                : Optional.empty();
          }
        };
    assertThat(RtmRules.eligible(wonByB(live(940, 1, 1), 20), List.of(refuseA))).isEmpty();
  }

  @Test
  void aTagWithRoomLeftStaysEligibleAndNewOrDepartedFranchisesAreNeverOffered() {
    // One "cap" slot used of 2: still room.
    assertThat(RtmRules.eligible(wonByB(live(940, 1, 1), 20), GUARDS)).contains(A);
    // A lot with no previous franchise (lot 3 is X1) and the winner being the previous franchise.
    AuctionState s = live(940, 1, 1);
    AuctionState byA =
        apply(
            s,
            List.of(
                com.paddleup.auction.model.Events.bidAccepted(
                    s.lastSeq() + 1,
                    T0.plusSeconds(7203),
                    1,
                    A,
                    USER_A,
                    UUID.randomUUID(),
                    20,
                    HAMMER)));
    assertThat(RtmRules.eligible(byA, GUARDS)).isEmpty();
    // C holds no previous squad, so it is never the previous franchise of anything.
    assertThat(s.rtmSetup().prevFranchise().values()).doesNotContain(C);
    assertThat(s.rtmSetup().cardsOf(C)).isZero();
  }

  @Test
  void aLotInTheAcceleratedRoundIsNotOffered() {
    AuctionState s = wonByB(live(940, 1, 1), 20);
    var b = s.edit();
    b.round = AuctionState.ACCELERATED;
    assertThat(RtmRules.eligible(b.build(), GUARDS)).isEmpty();
  }

  // ---- AC-10: invoke or pass ----

  @Test
  void passAndTimeoutAtTheOfferSellToTheWinnerAndKeepTheCard() {
    AuctionState offered = hammered(940, 1, 1);
    Instant now = HAMMER.plusSeconds(5);

    var passed = accept(offered, decide(offered, Intent.Kind.RTM_PASS, A, USER_A, 0, now));

    assertThat(passed.squads().get(B)).extracting("playerId").contains(PC2);
    assertThat(passed.purses().get(B)).isEqualTo(980);
    assertThat(passed.rtmSetup().cardsOf(A)).isEqualTo(1);
    assertThat(passed.rtm()).isNull();
    assertThat(passed.lastResult().franchiseId()).isEqualTo(B);

    List<AuctionEvent> timeout =
        TimerRules.due(offered, offered.deadline(), Duration.ofMinutes(2), GUARDS);
    assertThat(timeout)
        .extracting(AuctionEvent::kind)
        .containsExactly(EventKind.RTM_PASSED, EventKind.LOT_SOLD);
    assertThat(timeout.get(0).payload()).containsEntry("timeout", true);
    var sold = apply(offered, timeout);
    assertThat(sold.squads().get(B)).hasSize(1);
    assertThat(sold.rtmSetup().cardsOf(A)).isEqualTo(1);
  }

  @Test
  void onlyThePreviousFranchiseDecidesTheOfferAndOnlyAtThatStep() {
    AuctionState offered = hammered(940, 1, 1);
    Instant now = HAMMER.plusSeconds(5);

    assertRejected(
        decide(offered, Intent.Kind.RTM_INVOKE, B, USER_B, 0, now), Reason.NOT_YOUR_TURN);
    assertRejected(
        decide(offered, Intent.Kind.RTM_INVOKE, C, USER_C, 0, now), Reason.NOT_YOUR_TURN);
    assertRejected(decide(offered, Intent.Kind.RTM_RAISE, B, USER_B, 25, now), Reason.WRONG_STEP);
    assertRejected(decide(offered, Intent.Kind.RTM_MATCH, A, USER_A, 0, now), Reason.WRONG_STEP);
    assertRejected(
        decide(offered, Intent.Kind.RTM_INVOKE, null, USER_A, 0, now), Reason.NOT_A_FRANCHISE);
    // No offer at all.
    AuctionState plain = wonByB(live(940, 1, 1), 20);
    assertRejected(
        decide(plain, Intent.Kind.RTM_INVOKE, A, USER_A, 0, T0.plusSeconds(7205)), Reason.NO_RTM);
  }

  @Test
  void bidsPassesAndControlsAreRefusedWhileTheOfferIsOpen() {
    AuctionState offered = hammered(940, 1, 1);
    Instant now = HAMMER.plusSeconds(5);

    assertRejected(
        IntentRules.decide(offered, Intent.bid(UUID.randomUUID(), USER_A, A, 1, 25), now, GUARDS),
        Reason.RTM_PENDING);
    assertRejected(
        IntentRules.decide(offered, Intent.pass(UUID.randomUUID(), USER_A, A, 1), now, GUARDS),
        Reason.RTM_PENDING);
    var skip =
        ControlRules.decide(
            offered,
            new com.paddleup.auction.model.Control(
                com.paddleup.auction.model.Control.Action.SKIP,
                UUID.randomUUID(),
                USER_A,
                0,
                null,
                null),
            now,
            Duration.ofMinutes(2));
    assertRejected(skip, Reason.RTM_PENDING);
  }

  // ---- AC-11: raise or hold ----

  @Test
  void aRaiseBelowTheNextIncrementAboveThePurseOrASecondDecisionIsRejected() {
    AuctionState offered = hammered(940, 1, 1);
    AuctionState invoked =
        accept(
            offered, decide(offered, Intent.Kind.RTM_INVOKE, A, USER_A, 0, HAMMER.plusSeconds(5)));
    Instant now = HAMMER.plusSeconds(8);

    assertThat(invoked.rtm().step()).isEqualTo(Rtm.RAISE);
    assertThat(invoked.deadline()).isEqualTo(HAMMER.plusSeconds(5 + 20));
    assertRejected(
        decide(invoked, Intent.Kind.RTM_RAISE, B, USER_B, 24, now), Reason.RAISE_TOO_LOW);
    assertRejected(decide(invoked, Intent.Kind.RTM_RAISE, B, USER_B, 1001, now), Reason.PURSE);
    assertRejected(
        decide(invoked, Intent.Kind.RTM_RAISE, A, USER_A, 25, now), Reason.NOT_YOUR_TURN);
    assertRejected(decide(invoked, Intent.Kind.RTM_INVOKE, A, USER_A, 0, now), Reason.WRONG_STEP);

    var raised = accept(invoked, decide(invoked, Intent.Kind.RTM_RAISE, B, USER_B, 37, now));
    assertThat(raised.currentBid()).isEqualTo(37);
    assertThat(raised.rtm().step()).isEqualTo(Rtm.MATCH);
    assertThat(raised.deadline()).isEqualTo(now.plusSeconds(30));
    // The one decision is spent.
    assertRejected(decide(raised, Intent.Kind.RTM_HOLD, B, USER_B, 0, now), Reason.WRONG_STEP);
    assertRejected(decide(raised, Intent.Kind.RTM_RAISE, B, USER_B, 50, now), Reason.WRONG_STEP);
  }

  @Test
  void holdAndTimeoutAtTheRaiseStepBothKeepThePrice() {
    AuctionState invoked =
        accept(
            hammered(940, 1, 1),
            decide(
                hammered(940, 1, 1), Intent.Kind.RTM_INVOKE, A, USER_A, 0, HAMMER.plusSeconds(5)));

    var held =
        accept(invoked, decide(invoked, Intent.Kind.RTM_HOLD, B, USER_B, 0, HAMMER.plusSeconds(9)));
    assertThat(held.currentBid()).isEqualTo(20);
    assertThat(held.rtm().step()).isEqualTo(Rtm.MATCH);

    var timeout = TimerRules.due(invoked, invoked.deadline(), Duration.ofMinutes(2), GUARDS);
    assertThat(timeout).extracting(AuctionEvent::kind).containsExactly(EventKind.RTM_HELD);
    var afterTimeout = apply(invoked, timeout);
    assertThat(afterTimeout.currentBid()).isEqualTo(20);
    assertThat(afterTimeout.rtm().step()).isEqualTo(Rtm.MATCH);
    assertThat(afterTimeout.deadline()).isEqualTo(invoked.deadline().plusSeconds(30));
  }

  // ---- AC-12: match or decline ----

  private static AuctionState atMatch(long raiseTo) {
    AuctionState offered = hammered(940, 1, 1);
    AuctionState invoked =
        accept(
            offered, decide(offered, Intent.Kind.RTM_INVOKE, A, USER_A, 0, HAMMER.plusSeconds(5)));
    return raiseTo > 0
        ? accept(
            invoked,
            decide(invoked, Intent.Kind.RTM_RAISE, B, USER_B, raiseTo, HAMMER.plusSeconds(8)))
        : accept(
            invoked, decide(invoked, Intent.Kind.RTM_HOLD, B, USER_B, 0, HAMMER.plusSeconds(8)));
  }

  @Test
  void matchMovesThePlayerDebitsTheStandingAmountAndBurnsTheCardLeavingTheWinnerUntouched() {
    AuctionState s = atMatch(40);
    Instant now = HAMMER.plusSeconds(12);

    var matched = accept(s, decide(s, Intent.Kind.RTM_MATCH, A, USER_A, 0, now));

    assertThat(matched.squads().get(A)).extracting("playerId").contains(PC2);
    assertThat(matched.purses().get(A)).isEqualTo(940 - 40);
    assertThat(matched.purses().get(B)).isEqualTo(1000);
    assertThat(matched.squads().get(B)).isEmpty();
    assertThat(matched.rtmSetup().cardsOf(A)).isZero();
    assertThat(matched.rtmSetup().matchedLots()).containsExactly(1);
    assertThat(matched.rtm()).isNull();
    assertThat(matched.lastResult().franchiseId()).isEqualTo(A);
    assertThat(matched.lastResult().amount()).isEqualTo(40);
  }

  @Test
  void declineAndTimeoutGiveThePlayerToTheWinnerAtTheStandingAmountAndKeepTheCard() {
    AuctionState s = atMatch(40);

    var declined =
        accept(s, decide(s, Intent.Kind.RTM_DECLINE, A, USER_A, 0, HAMMER.plusSeconds(12)));
    assertThat(declined.squads().get(B)).extracting("playerId").contains(PC2);
    assertThat(declined.purses().get(B)).isEqualTo(1000 - 40);
    assertThat(declined.rtmSetup().cardsOf(A)).isEqualTo(1);

    var timeout = TimerRules.due(s, s.deadline(), Duration.ofMinutes(2), GUARDS);
    assertThat(timeout)
        .extracting(AuctionEvent::kind)
        .containsExactly(EventKind.RTM_DECLINED, EventKind.LOT_SOLD);
    var afterTimeout = apply(s, timeout);
    assertThat(afterTimeout.purses().get(B)).isEqualTo(960);
    assertThat(afterTimeout.rtmSetup().cardsOf(A)).isEqualTo(1);
  }

  @Test
  void aMatchThePreviousFranchiseCanNoLongerPayForIsRefusedButItCanDecline() {
    // A raised to 1000 is impossible, so give A a small purse: 30, enough for the 20 offer.
    AuctionState offered = hammered(30, 1, 1);
    AuctionState invoked =
        accept(
            offered, decide(offered, Intent.Kind.RTM_INVOKE, A, USER_A, 0, HAMMER.plusSeconds(5)));
    AuctionState raised =
        accept(
            invoked, decide(invoked, Intent.Kind.RTM_RAISE, B, USER_B, 45, HAMMER.plusSeconds(8)));

    assertRejected(
        decide(raised, Intent.Kind.RTM_MATCH, A, USER_A, 0, HAMMER.plusSeconds(9)), Reason.PURSE);
    assertThat(decide(raised, Intent.Kind.RTM_DECLINE, A, USER_A, 0, HAMMER.plusSeconds(9)))
        .isInstanceOf(Decision.Accepted.class);
  }

  // ---- AC-14: timers, pause, replay ----

  @Test
  void eachStepUsesItsOwnTimerAndPauseFreezesAndResumeRestoresTheStepDeadline() {
    AuctionState offered = hammered(940, 1, 1);
    Instant pauseAt = HAMMER.plusSeconds(10);
    var paused =
        accept(
            offered,
            ControlRules.decide(
                offered,
                new com.paddleup.auction.model.Control(
                    com.paddleup.auction.model.Control.Action.PAUSE,
                    UUID.randomUUID(),
                    USER_A,
                    0,
                    null,
                    null),
                pauseAt,
                Duration.ofMinutes(2)));

    assertThat(paused.deadline()).isNull();
    assertThat(paused.heldMs()).isEqualTo(20_000);
    assertThat(paused.rtm().step()).isEqualTo(Rtm.OFFER);
    assertThat(decide(paused, Intent.Kind.RTM_INVOKE, A, USER_A, 0, pauseAt.plusSeconds(1)))
        .isInstanceOf(Decision.PhaseError.class);

    Instant resumeAt = pauseAt.plusSeconds(100);
    var resumed =
        accept(
            paused,
            ControlRules.decide(
                paused,
                new com.paddleup.auction.model.Control(
                    com.paddleup.auction.model.Control.Action.RESUME,
                    UUID.randomUUID(),
                    USER_A,
                    0,
                    null,
                    null),
                resumeAt,
                Duration.ofMinutes(2)));
    assertThat(resumed.deadline()).isEqualTo(resumeAt.plusSeconds(20));
    assertThat(resumed.rtm()).isEqualTo(offered.rtm());
  }

  @Test
  void aRestartAfterTheStepDeadlinePassedGivesTheStepAFreshTimerOfItsOwnLength() {
    AuctionState invoked =
        accept(
            hammered(940, 1, 1),
            decide(
                hammered(940, 1, 1), Intent.Kind.RTM_INVOKE, A, USER_A, 0, HAMMER.plusSeconds(5)));
    Instant later = invoked.deadline().plusSeconds(500);

    var resume = TimerRules.resume(invoked, later);

    assertThat(resume).hasSize(1);
    assertThat(resume.get(0).instant("deadline")).isEqualTo(later.plusSeconds(20));
    assertThat(apply(invoked, resume).rtm().step()).isEqualTo(Rtm.RAISE);
  }

  @Test
  void aMatchCountsTowardTheTagLimitLikeARetentionAndAReopenGivesItBack() {
    // "cap" is limited to 1 and A has used none of it: lot 1 (PC2, a "cap" player) is offered.
    AuctionState live = live(940, 1, 0, 1);
    assertThat(RtmRules.eligible(wonByB(live, 20), GUARDS)).contains(A);
    AuctionState hammered =
        apply(
            wonByB(live, 20),
            TimerRules.due(wonByB(live, 20), HAMMER, Duration.ofMinutes(2), GUARDS));
    AuctionState invoked =
        accept(
            hammered,
            decide(hammered, Intent.Kind.RTM_INVOKE, A, USER_A, 0, HAMMER.plusSeconds(2)));
    AuctionState atMatch =
        accept(invoked, decide(invoked, Intent.Kind.RTM_HOLD, B, USER_B, 0, HAMMER.plusSeconds(8)));

    var matched =
        accept(
            atMatch, decide(atMatch, Intent.Kind.RTM_MATCH, A, USER_A, 0, HAMMER.plusSeconds(12)));

    assertThat(matched.rtmSetup().tagUsed().get(A)).containsEntry("cap", 1);
    // The limit is reached, so A is no longer offered another "cap" player.
    assertThat(
            matched.rtmSetup().tagUsed().get(A).get("cap")
                >= matched.rtmSetup().tagLimits().get("cap"))
        .isTrue();

    var decision =
        ControlRules.decide(
            matched,
            new com.paddleup.auction.model.Control(
                com.paddleup.auction.model.Control.Action.REOPEN,
                UUID.randomUUID(),
                USER_A,
                1,
                "mistake",
                null),
            HAMMER.plusSeconds(20),
            Duration.ofMinutes(2));
    var reopened = apply(matched, ((Decision.Accepted) decision).events());
    assertThat(reopened.rtmSetup().tagUsed().get(A)).containsEntry("cap", 0);
  }

  // ---- AC-16: re-open of a matched lot ----

  @Test
  void reopeningAMatchedLotGivesTheCardBackThenRefundsAndReopensAtBasePrice() {
    AuctionState s = atMatch(40);
    var matched = accept(s, decide(s, Intent.Kind.RTM_MATCH, A, USER_A, 0, HAMMER.plusSeconds(12)));
    assertThat(matched.rtmSetup().cardsOf(A)).isZero();

    var decision =
        ControlRules.decide(
            matched,
            new com.paddleup.auction.model.Control(
                com.paddleup.auction.model.Control.Action.REOPEN,
                UUID.randomUUID(),
                USER_A,
                1,
                "mistake",
                null),
            HAMMER.plusSeconds(20),
            Duration.ofMinutes(2));
    var events = ((Decision.Accepted) decision).events();
    assertThat(events)
        .extracting(AuctionEvent::kind)
        .containsExactly(EventKind.RTM_REVERSED, EventKind.LOT_REOPENED);
    // One event per intent id: the first carries it, so a resend is answered with that seq.
    assertThat(events.get(0).intentId()).isNotNull();
    assertThat(events.get(1).intentId()).isNull();
    var reopened = apply(matched, events);

    assertThat(reopened.rtmSetup().cardsOf(A)).isEqualTo(1);
    assertThat(reopened.rtmSetup().matchedLots()).isEmpty();
    assertThat(reopened.purses().get(A)).isEqualTo(940);
    assertThat(reopened.purses().get(B)).isEqualTo(1000);
    assertThat(reopened.squads().get(A)).extracting("playerId").doesNotContain(PC2);
    assertThat(reopened.queue().getFirst()).isEqualTo(reopened.lots().size());
    assertThat(reopened.lots().get(reopened.lots().size() - 1).basePrice()).isEqualTo(20);
  }

  @Test
  void
      reopeningADeclinedLotRestoresOnlyTheWinnerAsInTheControlsSpecAndAKeptPlayerCannotBeReopened() {
    AuctionState s = atMatch(40);
    var declined =
        accept(s, decide(s, Intent.Kind.RTM_DECLINE, A, USER_A, 0, HAMMER.plusSeconds(12)));
    var reopen =
        ControlRules.decide(
            declined,
            new com.paddleup.auction.model.Control(
                com.paddleup.auction.model.Control.Action.REOPEN,
                UUID.randomUUID(),
                USER_A,
                1,
                "redo",
                null),
            HAMMER.plusSeconds(20),
            Duration.ofMinutes(2));
    var events = ((Decision.Accepted) reopen).events();
    assertThat(events).extracting(AuctionEvent::kind).containsExactly(EventKind.LOT_REOPENED);
    var after = apply(declined, events);
    assertThat(after.purses().get(B)).isEqualTo(1000);
    assertThat(after.rtmSetup().cardsOf(A)).isEqualTo(1);

    // The lots A kept before the auction (5 and 6) were never played.
    var kept =
        ControlRules.decide(
            declined,
            new com.paddleup.auction.model.Control(
                com.paddleup.auction.model.Control.Action.REOPEN,
                UUID.randomUUID(),
                USER_A,
                5,
                "no",
                null),
            HAMMER.plusSeconds(20),
            Duration.ofMinutes(2));
    assertThat(kept).isEqualTo(new Decision.Rejected(Reason.RETAINED));
  }

  // ---- go-live from the closed window ----

  @Test
  void goLiveSeedsRetainedSquadsNumbersTheirLotsLastAndLeavesThemOutOfTheQueue() {
    AuctionState s = live(940, 1, 1);

    assertThat(s.lots()).hasSize(6);
    assertThat(s.queue()).doesNotContain(5, 6);
    assertThat(s.lots().get(4).playerId()).isEqualTo(RetentionFixtures.PC1);
    assertThat(s.squads().get(A)).hasSize(2).allMatch(x -> x.retained());
    assertThat(s.purses().get(A)).isEqualTo(940);
    assertThat(s.currentLot()).isEqualTo(1);
    assertThat(s.closed(5)).isTrue();
    assertThat(s.lotsClosed()).isZero();
  }
}
