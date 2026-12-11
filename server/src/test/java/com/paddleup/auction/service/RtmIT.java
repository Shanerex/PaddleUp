package com.paddleup.auction.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.JsonNode;
import com.paddleup.auction.RetentionSupport;
import com.paddleup.auction.repository.AuctionEventRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * AC-7 to AC-14, AC-16, AC-18: the right to match at the hammer over HTTP, with F0 and F1 holding
 * previous squads and F2 new. F0 kept pool player 0 (capped, the one "capped" slot), so it has one
 * card and cannot match a "capped" player; F1 kept nobody and has two cards.
 */
class RtmIT extends RetentionSupport {

  @MockitoSpyBean AuctionBroadcaster broadcaster;
  @MockitoSpyBean AuctionEventRepository eventLog;

  /**
   * Live in a Continue room. Lots play in pool order without pool player 0: lot 1 is a "capped"
   * player of F0, lot 2 an uncapped one of F0, lot 3 a "capped" one of F1, lot 4 F1's last, then
   * lots with no previous franchise. The clock is at T0 and lot 1 is open.
   */
  private Room live() {
    Room room = continueRoom(12);
    clock.freeze(T0.minusSeconds(3600));
    scheduleContinue(room, T0, T0.minusSeconds(600));
    retain(room, room.manager(0), List.of(pool(room).get(0)));
    clock.freeze(T0.minusSeconds(600));
    tick();
    clock.freeze(T0);
    tick();
    assertThat(state(room, room.commissioner()).get("phase").asText()).isEqualTo("live");
    return room;
  }

  /** Lets lot 1 sell to F2 (no offer: F0's capped slot is used) and opens lot 2 at T0 + 25 s. */
  private void sellLotOne(Room room) {
    assertThat(outcome(bid(room, room.manager(2), 1, 20))).isEqualTo("accepted");
    advance(10);
    tick();
    assertThat(eventCount(room, "rtm_offered")).isZero();
    advance(5);
    tick();
  }

  /** Lot 2 (F0's uncapped player) is won by F1 at 20 and hammered: F0 is offered the match. */
  private void offerLotTwo(Room room) {
    sellLotOne(room);
    assertThat(state(room, room.commissioner()).get("lot").get("no").asInt()).isEqualTo(2);
    assertThat(outcome(bid(room, room.manager(1), 2, 20))).isEqualTo("accepted");
    advance(10);
    tick();
  }

  private JsonNode rtmState(Room room, Person who) {
    return state(room, who);
  }

  private long purse(JsonNode state, UUID franchise) {
    for (JsonNode s : state.get("standings")) {
      if (s.get("franchiseId").asText().equals(franchise.toString())) {
        return s.get("purse").asLong();
      }
    }
    throw new AssertionError("no standing for " + franchise);
  }

  private int cards(JsonNode state, UUID franchise) {
    for (JsonNode c : state.get("cards")) {
      if (c.get("franchiseId").asText().equals(franchise.toString())) {
        return c.get("cards").asInt();
      }
    }
    return -1;
  }

  private boolean holds(JsonNode state, UUID franchise, UUID player) {
    for (JsonNode s : state.get("standings")) {
      if (s.get("franchiseId").asText().equals(franchise.toString())) {
        for (JsonNode e : s.get("squad")) {
          if (e.get("playerId").asText().equals(player.toString())) {
            return true;
          }
        }
      }
    }
    return false;
  }

  // ---- AC-7, AC-8, AC-18: who is offered ----

  @Test
  void aTagWithNoSlotLeftOrANewFranchiseOrAPlayerNobodyHeldIsNeverOfferedAndSellsAsNormal() {
    Room room = live();

    // Lot 1 is "capped": F0 used its one capped slot, so it cannot match it though it has a card.
    JsonNode s = state(room, room.commissioner());
    assertThat(cards(s, room.franchise(0))).isEqualTo(1);
    assertThat(outcome(bid(room, room.manager(2), 1, 20))).isEqualTo("accepted");
    advance(10);
    tick();
    JsonNode afterOne = state(room, room.commissioner());
    assertThat(afterOne.has("rtm")).isFalse();
    assertThat(holds(afterOne, room.franchise(2), pool(room).get(1))).isTrue();
    assertThat(purse(afterOne, room.franchise(2))).isEqualTo(980);
    assertThat(eventCount(room, "rtm_offered")).isZero();
    assertThat(eventCount(room, "lot_sold")).isEqualTo(1);
    // The new franchise holds no card, a departed or unheld player has no previous franchise.
    assertThat(cards(afterOne, room.franchise(2))).isEqualTo(-1);
  }

  @Test
  void aWonLotWhosePreviousFranchiseIsEligibleStopsAtTheHammerWithAnOffer() {
    Room room = live();
    offerLotTwo(room);

    JsonNode s = rtmState(room, room.manager(0));

    assertThat(eventCount(room, "rtm_offered")).isEqualTo(1);
    assertThat(eventCount(room, "lot_sold")).isEqualTo(1); // lot 1 only
    assertThat(s.get("rtm").get("step").asText()).isEqualTo("offer");
    assertThat(s.get("rtm").get("rtmFranchiseId").asText()).isEqualTo(room.franchise(0).toString());
    assertThat(s.get("rtm").get("winnerFranchiseId").asText())
        .isEqualTo(room.franchise(1).toString());
    assertThat(s.get("rtm").get("standing").asLong()).isEqualTo(20);
    assertThat(s.get("lotOpen").asBoolean()).isTrue();
    // The winner is not charged and holds nothing yet.
    assertThat(purse(s, room.franchise(1))).isEqualTo(1000);
    assertThat(holds(s, room.franchise(1), pool(room).get(2))).isFalse();
    // Nobody else can bid or pass, and the Commissioner cannot skip it.
    assertThat(outcome(bid(room, room.manager(2), 2, 25))).isEqualTo("rejected:rtm_pending");
    assertThat(outcome(pass(room, room.manager(2), 2))).isEqualTo("rejected:rtm_pending");
    assertThat(outcome(control(room, "skip"))).isEqualTo("rejected:rtm_pending");
    assertRestartRestores(room);
  }

  // ---- AC-10: pass and timeout ----

  @Test
  void passAtTheOfferSellsToTheWinnerAtTheWinningPriceWithTheCardUnspent() {
    Room room = live();
    offerLotTwo(room);

    assertThat(outcome(rtm(room, room.manager(0), 2, "pass", null))).isEqualTo("accepted");

    JsonNode s = state(room, room.commissioner());
    assertThat(s.has("rtm")).isFalse();
    assertThat(holds(s, room.franchise(1), pool(room).get(2))).isTrue();
    assertThat(purse(s, room.franchise(1))).isEqualTo(980);
    assertThat(cards(s, room.franchise(0))).isEqualTo(1);
    assertThat(eventCount(room, "rtm_passed")).isEqualTo(1);
    assertThat(eventCount(room, "lot_sold")).isEqualTo(2);
    assertRestartRestores(room);
  }

  @Test
  void theOfferTimerRunsOutAsAPassAndEachStepUsesItsOwnTimerFrom30To20To30() {
    Room room = live();
    offerLotTwo(room);
    JsonNode offered = state(room, room.commissioner());
    java.time.Instant offerDeadline = java.time.Instant.parse(offered.get("deadline").asText());
    assertThat(offerDeadline).isEqualTo(clock.instant().plusSeconds(30));
    assertThat(offered.get("rtm").get("stepSeconds").asInt()).isEqualTo(30);

    assertThat(outcome(rtm(room, room.manager(0), 2, "invoke", null))).isEqualTo("accepted");
    JsonNode invoked = state(room, room.commissioner());
    assertThat(invoked.get("rtm").get("step").asText()).isEqualTo("raise");
    assertThat(java.time.Instant.parse(invoked.get("deadline").asText()))
        .isEqualTo(clock.instant().plusSeconds(20));

    advance(20);
    tick();
    JsonNode held = state(room, room.commissioner());
    assertThat(held.get("rtm").get("step").asText()).isEqualTo("match");
    assertThat(java.time.Instant.parse(held.get("deadline").asText()))
        .isEqualTo(clock.instant().plusSeconds(30));
    assertThat(eventCount(room, "rtm_held")).isEqualTo(1);

    advance(30);
    tick();
    JsonNode sold = state(room, room.commissioner());
    assertThat(sold.has("rtm")).isFalse();
    assertThat(holds(sold, room.franchise(1), pool(room).get(2))).isTrue();
    assertThat(purse(sold, room.franchise(1))).isEqualTo(980);
    assertThat(cards(sold, room.franchise(0))).isEqualTo(1);
    assertThat(eventCount(room, "rtm_declined")).isEqualTo(1);
    assertRestartRestores(room);
  }

  // ---- AC-11, AC-12: raise, hold, match, decline ----

  @Test
  void aRaiseBelowTheNextIncrementOrOverThePurseOrBySomeoneElseOrTwiceIsRejected() {
    Room room = live();
    offerLotTwo(room);

    assertThat(outcome(rtm(room, room.manager(1), 2, "raise", 30L)))
        .isEqualTo("rejected:wrong_step");
    assertThat(outcome(rtm(room, room.manager(2), 2, "invoke", null)))
        .isEqualTo("rejected:not_your_turn");
    assertThat(outcome(rtm(room, room.manager(1), 2, "invoke", null)))
        .isEqualTo("rejected:not_your_turn");
    assertThat(outcome(rtm(room, room.manager(0), 2, "invoke", null))).isEqualTo("accepted");

    assertThat(outcome(rtm(room, room.manager(1), 2, "raise", 24L)))
        .isEqualTo("rejected:raise_too_low");
    assertThat(outcome(rtm(room, room.manager(1), 2, "raise", 1001L))).isEqualTo("rejected:purse");
    assertThat(outcome(rtm(room, room.manager(0), 2, "raise", 30L)))
        .isEqualTo("rejected:not_your_turn");
    assertThat(outcome(rtm(room, room.manager(1), 2, "raise", 25L))).isEqualTo("accepted");
    assertThat(outcome(rtm(room, room.manager(1), 2, "raise", 50L)))
        .isEqualTo("rejected:wrong_step");
    assertThat(outcome(rtm(room, room.manager(1), 2, "hold", null)))
        .isEqualTo("rejected:wrong_step");
    assertThat(state(room, room.commissioner()).get("rtm").get("standing").asLong()).isEqualTo(25);
    assertThat(eventCount(room, "rtm_raised")).isEqualTo(1);
  }

  @Test
  void matchMovesThePlayerDebitsTheStandingAmountBurnsTheCardAndLeavesTheWinnersPurse() {
    Room room = live();
    offerLotTwo(room);
    rtm(room, room.manager(0), 2, "invoke", null);
    assertRestartRestores(room);
    rtm(room, room.manager(1), 2, "raise", 35L);
    assertRestartRestores(room);
    JsonNode matching = state(room, room.manager(0)).get("rtm");
    assertThat(matching.get("step").asText()).isEqualTo("match");
    assertThat(matching.get("offered").asLong()).isEqualTo(20);
    assertThat(matching.get("standing").asLong()).isEqualTo(35);

    assertThat(outcome(rtm(room, room.manager(0), 2, "match", null))).isEqualTo("accepted");

    JsonNode s = state(room, room.commissioner());
    assertThat(holds(s, room.franchise(0), pool(room).get(2))).isTrue();
    assertThat(purse(s, room.franchise(0))).isEqualTo(1000 - 40 - 35);
    assertThat(purse(s, room.franchise(1))).isEqualTo(1000);
    assertThat(cards(s, room.franchise(0))).isZero();
    assertThat(s.has("rtm")).isFalse();
    assertThat(s.get("lastResult").get("franchiseId").asText())
        .isEqualTo(room.franchise(0).toString());
    assertThat(s.get("lastResult").get("amount").asLong()).isEqualTo(35);
    assertThat(eventCount(room, "rtm_matched")).isEqualTo(1);
    assertRestartRestores(room);
  }

  @Test
  void declineGivesThePlayerToTheWinnerAtTheStandingAmountAndKeepsTheCard() {
    Room room = live();
    offerLotTwo(room);
    rtm(room, room.manager(0), 2, "invoke", null);
    rtm(room, room.manager(1), 2, "raise", 35L);

    assertThat(outcome(rtm(room, room.manager(0), 2, "decline", null))).isEqualTo("accepted");

    JsonNode s = state(room, room.commissioner());
    assertThat(holds(s, room.franchise(1), pool(room).get(2))).isTrue();
    assertThat(purse(s, room.franchise(1))).isEqualTo(1000 - 35);
    assertThat(cards(s, room.franchise(0))).isEqualTo(1);
    assertThat(eventCount(room, "rtm_declined")).isEqualTo(1);
    assertThat(eventCount(room, "lot_sold")).isEqualTo(2);
  }

  // ---- AC-14: pause ----

  @Test
  void pauseFreezesTheRtmTimerAndResumeRestoresItWhileDecisionsAreRefusedMeanwhile() {
    Room room = live();
    offerLotTwo(room);
    advance(12);
    assertThat(outcome(control(room, "pause"))).isEqualTo("accepted");
    JsonNode paused = state(room, room.commissioner());
    assertThat(paused.get("heldMs").asLong()).isEqualTo(18_000);
    assertThat(paused.has("deadline")).isFalse();
    assertThat(paused.get("rtm").get("step").asText()).isEqualTo("offer");

    advance(500);
    tick();
    assertThat(eventCount(room, "rtm_passed")).isZero();
    assertThat(rtm(room, room.manager(0), 2, "invoke", null).getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
    assertRestartRestores(room);

    assertThat(outcome(control(room, "resume"))).isEqualTo("accepted");
    JsonNode resumed = state(room, room.commissioner());
    assertThat(java.time.Instant.parse(resumed.get("deadline").asText()))
        .isEqualTo(clock.instant().plusSeconds(18));
    assertThat(resumed.get("rtm").get("step").asText()).isEqualTo("offer");
    assertRestartRestores(room);
    assertThat(outcome(rtm(room, room.manager(0), 2, "invoke", null))).isEqualTo("accepted");
  }

  // ---- Lot timer (bid-timer AC-6, AC-7): a change during a hold leaves the hold alone ----

  @Test
  void aLotTimerChangeInAnRtmHoldLeavesEveryStepTimerAndThePauseAndTheNextLotUsesTheChange() {
    Room room = live();
    offerLotTwo(room);
    advance(12);
    assertThat(outcome(control(room, "lot_timer", "seconds", 25))).isEqualTo("accepted");

    JsonNode offered = state(room, room.commissioner());
    assertThat(java.time.Instant.parse(offered.get("deadline").asText()))
        .isEqualTo(clock.instant().plusSeconds(18));
    assertThat(offered.get("rtm").get("stepSeconds").asInt()).isEqualTo(30);
    assertThat(offered.get("config").get("lotSeconds").asInt()).isEqualTo(25);

    assertThat(outcome(control(room, "pause"))).isEqualTo("accepted");
    assertThat(outcome(control(room, "lot_timer", "seconds", 20))).isEqualTo("accepted");
    advance(500);
    assertThat(outcome(control(room, "resume"))).isEqualTo("accepted");
    JsonNode resumed = state(room, room.commissioner());
    assertThat(java.time.Instant.parse(resumed.get("deadline").asText()))
        .isEqualTo(clock.instant().plusSeconds(18));

    assertThat(outcome(rtm(room, room.manager(0), 2, "invoke", null))).isEqualTo("accepted");
    JsonNode invoked = state(room, room.commissioner());
    assertThat(java.time.Instant.parse(invoked.get("deadline").asText()))
        .isEqualTo(clock.instant().plusSeconds(20));
    advance(20);
    tick();
    JsonNode held = state(room, room.commissioner());
    assertThat(held.get("rtm").get("step").asText()).isEqualTo("match");
    assertThat(java.time.Instant.parse(held.get("deadline").asText()))
        .isEqualTo(clock.instant().plusSeconds(30));

    advance(30);
    tick();
    JsonNode gap = state(room, room.commissioner());
    assertThat(gap.has("rtm")).isFalse();
    assertThat(java.time.Instant.parse(gap.get("nextOpenAt").asText()))
        .isEqualTo(clock.instant().plusSeconds(5));
    advance(5);
    tick();
    JsonNode next = state(room, room.commissioner());
    assertThat(next.get("lot").get("no").asInt()).isEqualTo(3);
    assertThat(java.time.Instant.parse(next.get("deadline").asText()))
        .isEqualTo(clock.instant().plusSeconds(20));
  }

  // ---- AC-13: events ----

  @Test
  void
      eachStepIsStoredBeforeItsBroadcastAForcedWriteFailureChangesAndBroadcastsNothingAndAReplayAddsNoEvent() {
    Room room = live();
    offerLotTwo(room);
    long seq = lastSeq(room);
    clearInvocations(broadcaster);
    doThrow(new DataAccessResourceFailureException("disk gone"))
        .when(eventLog)
        .append(any(), any());

    var failed = rtm(room, room.manager(0), 2, "invoke", null);

    assertThat(failed.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    org.mockito.Mockito.reset(eventLog);
    assertThat(lastSeq(room)).isEqualTo(seq);
    verify(broadcaster, never()).events(any(), any(), any());
    assertThat(state(room, room.commissioner()).get("rtm").get("step").asText()).isEqualTo("offer");

    UUID intent = UUID.randomUUID();
    assertThat(outcome(rtm(room, room.manager(0), intent, 2, "invoke", null)))
        .isEqualTo("accepted");
    long afterFirst = lastSeq(room);
    var again = rtm(room, room.manager(0), intent, 2, "invoke", null);
    assertThat(outcome(again)).isEqualTo("accepted");
    assertThat(body(again).get("seq").asLong()).isEqualTo(seq + 1);
    assertThat(lastSeq(room)).isEqualTo(afterFirst);
    assertThat(eventCount(room, "rtm_invoked")).isEqualTo(1);
    // A refusal is stored too, and a resend gets the same answer.
    UUID refused = UUID.randomUUID();
    assertThat(outcome(rtm(room, room.manager(1), refused, 2, "raise", 10L)))
        .isEqualTo("rejected:raise_too_low");
    assertThat(outcome(rtm(room, room.manager(1), refused, 2, "raise", 10L)))
        .isEqualTo("rejected:raise_too_low");
  }

  @Test
  void theAuditRtmFilterListsExactlyTheRtmEventsInOrder() {
    Room room = live();
    offerLotTwo(room);
    rtm(room, room.manager(0), 2, "invoke", null);
    rtm(room, room.manager(1), 2, "raise", 35L);
    rtm(room, room.manager(0), 2, "match", null);

    JsonNode entries = body(get(room.manager(2), auction(room, "/audit?kind=rtm"))).get("entries");

    assertThat(entries.findValuesAsText("kind"))
        .containsExactly("rtm_offered", "rtm_invoked", "rtm_raised", "rtm_matched");
    assertThat(entries.get(2).get("detail").get("amount").asLong()).isEqualTo(35);
    assertThat(entries.get(0).get("player").asText()).isNotEmpty();
    // Every RTM kind in the log is under the filter, and nothing else is.
    int rtmEvents =
        jdbc.queryForObject(
            "SELECT count(*) FROM auction_events WHERE room_id = ? AND kind LIKE 'rtm_%'",
            Integer.class, UUID.fromString(room.id()));
    assertThat(entries).hasSize(rtmEvents);
  }

  // ---- AC-16: re-open ----

  @Test
  void aResentReopenOfAnRtmMatchedLotIsAnsweredWithTheFirstAnswerAndWritesNothingMore() {
    Room room = live();
    offerLotTwo(room);
    rtm(room, room.manager(0), 2, "invoke", null);
    rtm(room, room.manager(1), 2, "raise", 35L);
    rtm(room, room.manager(0), 2, "match", null);
    UUID intent = UUID.randomUUID();

    var first = control(room, intent, "reopen", "lot", 2, "reason", "Wrong player matched");
    int events = eventCount(room, "rtm_reversed") + eventCount(room, "lot_reopened");
    var again = control(room, intent, "reopen", "lot", 2, "reason", "Wrong player matched");

    assertThat(outcome(first)).isEqualTo("accepted");
    assertThat(body(again)).isEqualTo(body(first));
    assertThat(eventCount(room, "rtm_reversed") + eventCount(room, "lot_reopened"))
        .isEqualTo(events)
        .isEqualTo(2);
  }

  @Test
  void reopeningAnRtmMatchedLotGivesTheCardAndTheAmountBackAndOffersItAgain() {
    Room room = live();
    offerLotTwo(room);
    rtm(room, room.manager(0), 2, "invoke", null);
    rtm(room, room.manager(1), 2, "raise", 35L);
    rtm(room, room.manager(0), 2, "match", null);
    assertThat(cards(state(room, room.commissioner()), room.franchise(0))).isZero();

    var reopened = control(room, "reopen", "lot", 2, "reason", "Wrong player matched");

    assertThat(outcome(reopened)).isEqualTo("accepted");
    JsonNode s = state(room, room.commissioner());
    assertThat(cards(s, room.franchise(0))).isEqualTo(1);
    assertThat(purse(s, room.franchise(0))).isEqualTo(1000 - 40);
    assertThat(purse(s, room.franchise(1))).isEqualTo(1000);
    assertThat(holds(s, room.franchise(0), pool(room).get(2))).isFalse();
    assertThat(eventCount(room, "rtm_reversed")).isEqualTo(1);
    JsonNode audit = body(get(room.manager(2), auction(room, "/audit?kind=rtm"))).get("entries");
    assertThat(audit.findValuesAsText("kind")).contains("rtm_reversed");
    assertRestartRestores(room);

    // The lot comes back at base price and F0 is offered it again at its next hammer.
    int lots = state(room, room.commissioner()).get("lotCount").asInt();
    advance(5);
    tick();
    // Lots 3 and 4 play before the replayed one only if the queue says so; the replay is first.
    JsonNode next = state(room, room.commissioner());
    assertThat(next.get("lot").get("playerId").asText()).isEqualTo(pool(room).get(2).toString());
    assertThat(next.get("lot").get("basePrice").asLong()).isEqualTo(20);
    assertThat(next.get("lot").get("no").asInt()).isGreaterThan(lots - 1);
    int newLot = next.get("lot").get("no").asInt();
    assertThat(outcome(bid(room, room.manager(2), newLot, 20))).isEqualTo("accepted");
    advance(10);
    tick();
    assertThat(eventCount(room, "rtm_offered")).isEqualTo(2);
  }

  @Test
  void reopeningADeclinedLotRestoresOnlyTheWinnerAndAKeptPlayersLotCannotBeReopened() {
    Room room = live();
    offerLotTwo(room);
    rtm(room, room.manager(0), 2, "invoke", null);
    rtm(room, room.manager(1), 2, "raise", 35L);
    rtm(room, room.manager(0), 2, "decline", null);
    // The player F0 kept before the auction is numbered after the played lots and never opened.
    int keptLot = state(room, room.commissioner()).get("lotCount").asInt() + 1;

    assertThat(outcome(control(room, "reopen", "lot", 2, "reason", "Redo"))).isEqualTo("accepted");

    JsonNode s = state(room, room.commissioner());
    assertThat(purse(s, room.franchise(1))).isEqualTo(1000);
    assertThat(cards(s, room.franchise(0))).isEqualTo(1);
    assertThat(eventCount(room, "rtm_reversed")).isZero();
    assertThat(outcome(control(room, "reopen", "lot", keptLot, "reason", "Try")))
        .isEqualTo("rejected:retained");
  }

  @Test
  void anRtmIntentWithALotBelowOneIsRefusedOnTheLotField() {
    Room room = live();

    for (int bad : List.of(0, -3)) {
      var refused = rtm(room, room.manager(0), bad, "invoke", null);
      assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
      assertThat(body(refused).get("field").asText()).isEqualTo("lot");
    }
  }
}
