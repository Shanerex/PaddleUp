package com.paddleup.auction.service;

import static com.paddleup.auction.service.AuctionFixtures.A;
import static com.paddleup.auction.service.AuctionFixtures.GUARDS;
import static com.paddleup.auction.service.AuctionFixtures.RESUME_LOBBY;
import static com.paddleup.auction.service.AuctionFixtures.T0;
import static com.paddleup.auction.service.AuctionFixtures.USER_A;
import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.auction.model.AuctionEvent;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Control;
import com.paddleup.auction.model.Decision;
import com.paddleup.auction.model.EventKind;
import com.paddleup.auction.model.Events;
import com.paddleup.auction.model.Intent;
import com.paddleup.auction.model.Phase;
import com.paddleup.auction.model.Reason;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * AC-1, AC-4, AC-5, AC-11, AC-13, AC-14, AC-18: the one lot timer as pure rules: the go-live
 * snapshot and an old log, the opening clock, the reset after a bid, the control per state, and
 * what a lifeline leaves alone.
 */
class LotTimerRulesTest {

  private static AuctionState replay(AuctionState s, AuctionEvent... events) {
    return AuctionReducer.replay(s, List.of(events));
  }

  private static AuctionState change(AuctionState s, int to) {
    return replay(s, Events.lotTimerChanged(s.lastSeq() + 1, T0, USER_A, null, s.lotSeconds(), to));
  }

  private static Decision lotTimer(AuctionState s, int seconds) {
    var control =
        new Control(Control.Action.LOT_TIMER, UUID.randomUUID(), USER_A, 0, null, null, seconds);
    return ControlRules.decide(s, control, T0.plusSeconds(3), RESUME_LOBBY);
  }

  // ---- T-6: the go-live snapshot and the reducer -----------------------------------------

  @Test
  void goLiveWritesTheLotTimerAndNoOpenOrBidKeys() {
    var payload = AuctionFixtures.started(1).payload();

    assertThat(payload.get("lotSeconds")).isEqualTo(10);
    assertThat(payload).doesNotContainKeys("openSeconds", "bidSeconds");
  }

  @Test
  void theReducerReadsTheLotTimerAndALotCopiesItWhenItOpens() {
    var s = AuctionFixtures.lotOneOpen();

    assertThat(s.lotSeconds()).isEqualTo(10);
    assertThat(s.openLotSeconds()).isEqualTo(10);
  }

  @Test
  void aLogWrittenBeforeTheLotTimerReplaysWithBidSecondsClamped() {
    for (int[] c : new int[][] {{15, 15}, {60, 30}, {2, 5}, {30, 30}, {5, 5}}) {
      var payload = new LinkedHashMap<>(AuctionFixtures.started(1).payload());
      payload.remove("lotSeconds");
      payload.put("openSeconds", 20);
      payload.put("bidSeconds", c[0]);
      var old = new AuctionEvent(1, T0, EventKind.AUCTION_STARTED, null, null, null, null, payload);

      var s =
          replay(
              AuctionState.initial(AuctionFixtures.ROOM, AuctionFixtures.catalog()),
              old,
              Events.lotOpened(2, T0, 1, T0.plusSeconds(20)));

      assertThat(s.lotSeconds()).as("bidSeconds %d", c[0]).isEqualTo(c[1]);
      assertThat(s.openLotSeconds()).isEqualTo(c[1]);
    }
  }

  @Test
  void aChangeSetsTheValueInForceButNotTheOpenLotsValueUntilTheNextLotOpens() {
    var s = change(AuctionFixtures.lotOneOpen(), 20);

    assertThat(s.lotSeconds()).isEqualTo(20);
    assertThat(s.openLotSeconds()).isEqualTo(10);

    var closed = replay(s, Events.lotUnsold(s.lastSeq() + 1, T0, 1));
    var opened = replay(closed, Events.lotOpened(closed.lastSeq() + 1, T0, 2, T0.plusSeconds(20)));
    assertThat(opened.openLotSeconds()).isEqualTo(20);
  }

  // ---- T-7: where the value is read -----------------------------------------------------

  @Test
  void aLotOpensOnTheTimerInForceWithAClockOfThatLength() {
    var s = AuctionFixtures.lotOneOpen();
    var closed = AuctionReducer.replay(s, AuctionFixtures.due(s, T0.plusSeconds(20)));
    var changed = change(closed, 25);

    var due = AuctionFixtures.due(changed, changed.nextOpenAt());

    assertThat(due.get(0).kind()).isEqualTo(EventKind.LOT_OPENED);
    assertThat(due.get(0).instant("deadline")).isEqualTo(changed.nextOpenAt().plusSeconds(25));
  }

  @Test
  void aNewAuctionsFirstLotAndEveryBidResetUseTenSeconds() {
    var s = AuctionFixtures.lotOneOpen();
    var closed = AuctionReducer.replay(s, AuctionFixtures.due(s, T0.plusSeconds(20)));
    var due = AuctionFixtures.due(closed, closed.nextOpenAt());
    assertThat(due.get(0).instant("deadline")).isEqualTo(closed.nextOpenAt().plusSeconds(10));

    var open = AuctionReducer.replay(closed, due);
    Instant at = open.deadline().minusSeconds(4);
    var bid =
        (Decision.Accepted)
            IntentRules.decide(open, Intent.bid(UUID.randomUUID(), USER_A, A, 2, 20), at, GUARDS);
    assertThat(bid.events().get(0).instant("deadline")).isEqualTo(at.plusSeconds(10));
  }

  @Test
  void aBidAfterAChangeResetsToTheValueTheLotOpenedWith() {
    var s = change(AuctionFixtures.lotOneOpen(), 20);
    Instant at = T0.plusSeconds(4);

    var bid =
        (Decision.Accepted)
            IntentRules.decide(s, Intent.bid(UUID.randomUUID(), USER_A, A, 1, 20), at, GUARDS);

    assertThat(bid.events().get(0).instant("deadline")).isEqualTo(at.plusSeconds(10));
  }

  @Test
  void aRestartResumeUsesTheValueTheLotOpenedWithNotTheNewOne() {
    var s = change(AuctionFixtures.lotOneOpen(), 20);

    var resume = TimerRules.resume(s, T0.plusSeconds(500));

    assertThat(resume.get(0).instant("deadline")).isEqualTo(T0.plusSeconds(510));
  }

  @Test
  void theFirstAcceleratedLotOpensOnTheTimerInForce() {
    var nominating = state("nominating");
    var changed = change(nominating, 18);
    var pick =
        Events.picksSubmitted(changed.lastSeq() + 1, T0, A, USER_A, UUID.randomUUID(), List.of(1));
    var picked = replay(changed, pick);

    var end =
        (Decision.Accepted)
            ControlRules.decide(
                picked,
                new Control(Control.Action.END_ROUND, UUID.randomUUID(), USER_A, 0, null, null),
                T0.plusSeconds(100),
                RESUME_LOBBY);

    assertThat(end.events().get(1).kind()).isEqualTo(EventKind.LOT_OPENED);
    assertThat(end.events().get(1).instant("deadline")).isEqualTo(T0.plusSeconds(118));
  }

  // ---- T-8: the control, per state -------------------------------------------------------

  /** One state per matrix row; the value in force is 10 in each. */
  private static AuctionState state(String name) {
    var open = AuctionFixtures.lotOneOpen();
    return switch (name) {
      case "none" -> AuctionState.initial(AuctionFixtures.ROOM, AuctionFixtures.catalog());
      case "scheduled" ->
          replay(
              AuctionState.initial(AuctionFixtures.ROOM, AuctionFixtures.catalog()),
              Events.scheduled(1, T0, USER_A, T0.plusSeconds(60)));
      case "open lot" -> open;
      case "gap" -> replay(open, Events.lotUnsold(open.lastSeq() + 1, T0, 1));
      case "paused" -> replay(open, Events.paused(3, T0, USER_A, null, 1, 5000));
      case "adjourned" ->
          replay(open, Events.adjourned(3, T0, USER_A, null, T0.plusSeconds(600), 5000));
      case "resume lobby" ->
          replay(
              open,
              Events.adjourned(3, T0, USER_A, null, T0.plusSeconds(600), 5000),
              Events.resumeLobbyOpened(4, T0, null, null, T0.plusSeconds(700)));
      case "main done", "nominating", "ended" -> {
        AuctionState s = open;
        while (s.phase() == Phase.LIVE) {
          var due = AuctionFixtures.due(s, s.lotOpen() ? s.deadline() : s.nextOpenAt());
          s = AuctionReducer.replay(s, due);
        }
        if (name.equals("nominating")) {
          s = replay(s, Events.nominatingOpened(s.lastSeq() + 1, T0, USER_A, null));
        } else if (name.equals("ended")) {
          s = replay(s, Events.auctionEnded(s.lastSeq() + 1, T0, USER_A, null));
        }
        yield s;
      }
      default -> throw new IllegalArgumentException(name);
    };
  }

  static Stream<Arguments> matrix() {
    return Stream.of(
        Arguments.of("none", false),
        Arguments.of("scheduled", false),
        Arguments.of("open lot", true),
        Arguments.of("gap", true),
        Arguments.of("paused", true),
        Arguments.of("adjourned", true),
        Arguments.of("resume lobby", true),
        Arguments.of("main done", true),
        Arguments.of("nominating", true),
        Arguments.of("ended", false));
  }

  @ParameterizedTest(name = "{0}: accepted={1}")
  @MethodSource("matrix")
  void theControlIsAcceptedInEveryStateButTheLobbyAndEnded(String name, boolean accepted) {
    var s = state(name);

    Decision d = lotTimer(s, 20);

    if (accepted) {
      assertThat(d).isInstanceOf(Decision.Accepted.class);
      var events = ((Decision.Accepted) d).events();
      assertThat(events).hasSize(1);
      assertThat(events.get(0).kind()).isEqualTo(EventKind.LOT_TIMER_CHANGED);
      assertThat(events.get(0).payload()).containsEntry("from", 10).containsEntry("to", 20);
      assertThat(events.get(0).seq()).isEqualTo(s.lastSeq() + 1);
      var after = AuctionReducer.replay(s, events);
      assertThat(after.lotSeconds()).isEqualTo(20);
      assertThat(after.openLotSeconds()).isEqualTo(s.openLotSeconds());
      assertThat(after.phase()).isEqualTo(s.phase());
      assertThat(after.deadline()).isEqualTo(s.deadline());
      assertThat(after.nextOpenAt()).isEqualTo(s.nextOpenAt());
      assertThat(after.heldMs()).isEqualTo(s.heldMs());
    } else {
      assertThat(d).isEqualTo(new Decision.Rejected(Reason.WRONG_PHASE));
    }
  }

  @ParameterizedTest(name = "{0}: equal value")
  @MethodSource("matrix")
  void theValueAlreadyInForceIsRefusedUnchangedWithNoEvent(String name, boolean accepted) {
    var s = state(name);

    Decision d = lotTimer(s, s.lotSeconds());

    assertThat(d)
        .isEqualTo(new Decision.Rejected(accepted ? Reason.UNCHANGED : Reason.WRONG_PHASE));
  }

  @ParameterizedTest(name = "{0} seconds")
  @ValueSource(ints = {-1, 0, 4, 31, 200})
  void aValueOutsideFiveToThirtyIsRefusedWithNoEvent(int seconds) {
    var s = AuctionFixtures.lotOneOpen();

    assertThat(lotTimer(s, seconds)).isEqualTo(new Decision.Rejected(Reason.OUT_OF_RANGE));
  }

  @ParameterizedTest(name = "{0} seconds")
  @ValueSource(ints = {5, 30})
  void theBoundsThemselvesAreAccepted(int seconds) {
    var s = AuctionFixtures.lotOneOpen();

    assertThat(lotTimer(s, seconds)).isInstanceOf(Decision.Accepted.class);
  }

  @Test
  void aSecondChangeIsComparedWithTheValueTheFirstSet() {
    var s = change(AuctionFixtures.lotOneOpen(), 20);

    assertThat(lotTimer(s, 20)).isEqualTo(new Decision.Rejected(Reason.UNCHANGED));
    var back = (Decision.Accepted) lotTimer(s, 10);
    assertThat(back.events().get(0).payload()).containsEntry("from", 20).containsEntry("to", 10);
  }

  // ---- T-17: a lifeline never moves the clock --------------------------------------------

  @Test
  void aLifelineSpentDuringALotLeavesTheDeadlineAndTimersUnchanged() {
    var s = AuctionFixtures.lotOneOpen();
    Map<String, Object> payload = Map.of("type", "scout");
    var spent =
        new AuctionEvent(
            s.lastSeq() + 1,
            T0.plusSeconds(2),
            EventKind.LIFELINE_SPENT,
            A,
            1,
            USER_A,
            null,
            payload);
    var refunded =
        new AuctionEvent(
            s.lastSeq() + 2,
            T0.plusSeconds(3),
            EventKind.LIFELINE_REFUNDED,
            A,
            1,
            USER_A,
            null,
            payload);

    var after = replay(s, spent, refunded);

    assertThat(after.deadline()).isEqualTo(s.deadline());
    assertThat(after.lotSeconds()).isEqualTo(s.lotSeconds());
    assertThat(after.openLotSeconds()).isEqualTo(s.openLotSeconds());
    assertThat(after.nextOpenAt()).isEqualTo(s.nextOpenAt());
    assertThat(after.lotOpen()).isTrue();
  }
}
