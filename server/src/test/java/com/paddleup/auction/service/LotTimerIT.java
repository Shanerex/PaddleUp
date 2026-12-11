package com.paddleup.auction.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.paddleup.auction.AbstractAuctionIT;
import com.paddleup.auction.model.AuctionEvent;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * The one lot timer over HTTP with a stepped clock: Room settings before go-live, the lot_timer
 * control after it, and the rule that a change applies from the next lot to open.
 */
class LotTimerIT extends AbstractAuctionIT {

  @MockitoSpyBean AuctionBroadcaster broadcaster;

  private JsonNode view(Room room) {
    return state(room, room.commissioner());
  }

  private ResponseEntity<String> lotTimer(Room room, Object seconds) {
    return control(room, "lot_timer", "seconds", seconds);
  }

  private Instant deadline(Room room) {
    return Instant.parse(view(room).get("deadline").asText());
  }

  private int lotSeconds(Room room) {
    return view(room).get("config").get("lotSeconds").asInt();
  }

  private ObjectNode config(Room room) {
    return (ObjectNode) body(get(room.commissioner(), "/api/rooms/" + room.id())).get("config");
  }

  private ResponseEntity<String> saveConfig(Person who, Room room, ObjectNode config) {
    return put(
        who,
        "/api/rooms/" + room.id() + "/config",
        Map.of("version", configVersion(room.commissioner(), room.id()), "config", config));
  }

  // ---- Room settings: before go-live (AC-1, AC-3, AC-13, AC-18) --------------------------

  @Test
  void aPreLiveSaveWritesNoAuctionEventNoRejectionNoBroadcastAndGoLiveHoldsTheValue() {
    Room room = room(2, 6);
    ObjectNode config = config(room);
    assertThat(config.get("lotSeconds").asInt()).isEqualTo(10);
    clearInvocations(broadcaster);

    config.put("lotSeconds", 25);
    var saved = saveConfig(room.commissioner(), room, config);

    assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
    assertThat(lastSeq(room)).isZero();
    assertThat(rejectionCount(room)).isZero();
    verify(broadcaster, never()).events(any(), any(), any());
    goLive(room);
    assertThat(lotSeconds(room)).isEqualTo(25);
    assertThat(deadline(room)).isEqualTo(T0.plusSeconds(25));
    JsonNode started = events(room, room.commissioner(), 0).get("events").get(1).get("payload");
    assertThat(started.get("lotSeconds").asInt()).isEqualTo(25);
  }

  @Test
  void aManagersSaveIs403AndASaveAfterGoLiveIs409RoomLockedAndTheValueStands() {
    Room room = room(2, 6);
    ObjectNode config = config(room);
    config.put("lotSeconds", 22);

    var manager = saveConfig(room.manager(0), room, config);

    assertThat(manager.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(config(room).get("lotSeconds").asInt()).isEqualTo(10);

    goLive(room);
    var late = saveConfig(room.commissioner(), room, config);

    assertThat(late.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(body(late).get("error").asText()).isEqualTo("room_locked");
    assertThat(lotSeconds(room)).isEqualTo(10);
    assertThat(eventCount(room, "lot_timer_changed")).isZero();
  }

  /** AC-12: rooms stored before the one lot timer go live on the mapped value. */
  @Test
  void roomsMigratedFromOldTimersGoLiveWithTheMappedValue() throws Exception {
    Room thirtyFifteen = room(2, 6);
    Room outOfRange = room(2, 6);
    Room tooLow = room(2, 6);
    String oldShape = "config - 'lotSeconds' || '{\"openSeconds\":%d,\"bidSeconds\":%d}'::jsonb";
    for (var r :
        List.of(
            new Object[] {thirtyFifteen, 30, 15},
            new Object[] {outOfRange, 3, 60},
            new Object[] {tooLow, 200, 1})) {
      jdbc.update(
          "UPDATE rooms SET config = "
              + oldShape.formatted((int) r[1], (int) r[2])
              + " WHERE id = ?",
          UUID.fromString(((Room) r[0]).id()));
    }
    jdbc.execute(
        new ClassPathResource("db/migration/V17__lot_timer.sql")
            .getContentAsString(StandardCharsets.UTF_8));

    for (var r :
        List.of(
            new Object[] {thirtyFifteen, 15},
            new Object[] {outOfRange, 30},
            new Object[] {tooLow, 5})) {
      Room room = (Room) r[0];
      int mapped = (int) r[1];
      assertThat(config(room).get("lotSeconds").asInt()).isEqualTo(mapped);
      assertThat(config(room).has("openSeconds")).isFalse();
      goLive(room);
      assertThat(lotSeconds(room)).isEqualTo(mapped);
      assertThat(deadline(room)).isEqualTo(T0.plusSeconds(mapped));
    }
  }

  // ---- The control: who and what (AC-2, AC-3) -------------------------------------------

  @Test
  void aManagerIs403FirstEvenWithABadValueAndNothingIsWritten() {
    Room room = room(2, 6);
    goLive(room);
    long seq = lastSeq(room);
    clearInvocations(broadcaster);

    for (Object seconds : new Object[] {15, 99, -1}) {
      var response =
          controlAs(room, room.manager(0), UUID.randomUUID(), "lot_timer", "seconds", seconds);
      assertThat(response.getStatusCode()).as("%s", seconds).isEqualTo(HttpStatus.FORBIDDEN);
    }

    assertThat(lastSeq(room)).isEqualTo(seq);
    assertThat(rejectionCount(room)).isZero();
    verify(broadcaster, never()).events(any(), any(), any());
    assertThat(lotSeconds(room)).isEqualTo(10);
  }

  @Test
  void outOfRangeMissingFloatAndTextValuesAre400WithNoEventAndNoRejection() {
    Room room = room(2, 6);
    goLive(room);
    long seq = lastSeq(room);

    for (Object seconds : new Object[] {4, 31, 0, -1, 12.5, "12", "abc"}) {
      var response = lotTimer(room, seconds);
      assertThat(response.getStatusCode()).as("%s", seconds).isEqualTo(HttpStatus.BAD_REQUEST);
    }
    assertThat(control(room, "lot_timer").getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);

    assertThat(lastSeq(room)).isEqualTo(seq);
    assertThat(rejectionCount(room)).isZero();
    assertThat(lotSeconds(room)).isEqualTo(10);
  }

  @Test
  void fiveAndThirtyAreAcceptedLive() {
    Room room = room(2, 6);
    goLive(room);

    assertThat(outcome(lotTimer(room, 5))).isEqualTo("accepted");
    assertThat(lotSeconds(room)).isEqualTo(5);
    assertThat(outcome(lotTimer(room, 30))).isEqualTo("accepted");
    assertThat(lotSeconds(room)).isEqualTo(30);
    assertThat(eventCount(room, "lot_timer_changed")).isEqualTo(2);
  }

  // ---- Next lot semantics (AC-4, AC-5) ---------------------------------------------------

  @Test
  void aChangeWithALotOpenKeepsThatLotsClockAndTheNextLotUsesTheNewValue() {
    Room room = room(2, 6);
    goLive(room);
    advance(2);

    assertThat(outcome(lotTimer(room, 20))).isEqualTo("accepted");

    JsonNode changed = view(room);
    assertThat(changed.get("config").get("lotSeconds").asInt()).isEqualTo(20);
    assertThat(changed.get("config").get("openLotSeconds").asInt()).isEqualTo(10);
    assertThat(deadline(room)).isEqualTo(T0.plusSeconds(10));
    assertThat(outcome(bid(room, room.manager(0), 1, 20))).isEqualTo("accepted");
    assertThat(deadline(room)).isEqualTo(T0.plusSeconds(12));
    advance(10);
    tick();
    assertThat(eventCount(room, "lot_sold")).isEqualTo(1);
    advance(5);
    tick();
    assertThat(view(room).get("lot").get("no").asInt()).isEqualTo(2);
    assertThat(deadline(room)).isEqualTo(clock.instant().plusSeconds(20));
    advance(3);
    assertThat(outcome(bid(room, room.manager(1), 2, 20))).isEqualTo("accepted");
    assertThat(deadline(room)).isEqualTo(clock.instant().plusSeconds(20));
    assertThat(view(room).get("config").get("openLotSeconds").asInt()).isEqualTo(20);
  }

  @Test
  void aChangeBetweenLotsIsUsedByTheLotAboutToOpenForOpeningAndReset() {
    Room room = room(2, 6);
    goLive(room);
    advance(10);
    tick();
    assertThat(view(room).get("lotOpen").asBoolean()).isFalse();
    Instant gapEnds = Instant.parse(view(room).get("nextOpenAt").asText());

    assertThat(outcome(lotTimer(room, 7))).isEqualTo("accepted");

    assertThat(Instant.parse(view(room).get("nextOpenAt").asText())).isEqualTo(gapEnds);
    advance(5);
    tick();
    assertThat(deadline(room)).isEqualTo(clock.instant().plusSeconds(7));
    advance(2);
    assertThat(outcome(bid(room, room.manager(0), 2, 20))).isEqualTo("accepted");
    assertThat(deadline(room)).isEqualTo(clock.instant().plusSeconds(7));
  }

  @Test
  void aChangeInTheAcceleratedRoundAppliesToTheNextLotToOpen() {
    Room room = room(2, 2);
    goLive(room);
    for (int lot = 1; lot <= 2; lot++) {
      advance(10);
      tick();
      advance(5);
      tick();
    }
    assertThat(view(room).get("phase").asText()).isEqualTo("main_done");
    control(room, "open_round");
    picks(room, room.manager(0), List.of(1, 2));
    picks(room, room.manager(1), List.of(1, 2));
    assertThat(outcome(lotTimer(room, 15))).isEqualTo("accepted");
    assertThat(outcome(control(room, "end_round"))).isEqualTo("accepted");
    assertThat(view(room).get("round").asText()).isEqualTo("accelerated");
    assertThat(view(room).get("lot").get("no").asInt()).isEqualTo(3);
    assertThat(deadline(room)).isEqualTo(clock.instant().plusSeconds(15));

    advance(4);
    assertThat(outcome(lotTimer(room, 8))).isEqualTo("accepted");
    assertThat(deadline(room)).isEqualTo(clock.instant().plusSeconds(11));
    assertThat(outcome(bid(room, room.manager(0), 3, 20))).isEqualTo("accepted");
    assertThat(deadline(room)).isEqualTo(clock.instant().plusSeconds(15));
    advance(15);
    tick();
    advance(5);
    tick();

    assertThat(view(room).get("lot").get("no").asInt()).isEqualTo(4);
    assertThat(deadline(room)).isEqualTo(clock.instant().plusSeconds(8));
  }

  // ---- Pause (AC-6, AC-7) ----------------------------------------------------------------

  @Test
  void aChangeWhilePausedLeavesTheRemainingClockAndTheNextLotUsesTheNewValue() {
    Room room = room(2, 6);
    goLive(room);
    advance(4);
    assertThat(outcome(control(room, "pause"))).isEqualTo("accepted");

    assertThat(outcome(lotTimer(room, 20))).isEqualTo("accepted");
    advance(3600);
    assertThat(outcome(control(room, "resume"))).isEqualTo("accepted");

    assertThat(deadline(room)).isEqualTo(clock.instant().plusSeconds(6));
    assertThat(outcome(bid(room, room.manager(0), 1, 20))).isEqualTo("accepted");
    assertThat(deadline(room)).isEqualTo(clock.instant().plusSeconds(10));
    advance(10);
    tick();
    JsonNode gap = view(room);
    assertThat(Instant.parse(gap.get("nextOpenAt").asText()))
        .isEqualTo(clock.instant().plusSeconds(5));
    advance(5);
    tick();
    assertThat(deadline(room)).isEqualTo(clock.instant().plusSeconds(20));
  }

  @Test
  void aChangeWhilePausedInAGapLeavesTheGapAndTheNextLotUsesTheNewValue() {
    Room room = room(2, 6);
    goLive(room);
    advance(10);
    tick();
    advance(2);
    control(room, "pause");
    assertThat(view(room).get("heldMs").asLong()).isEqualTo(3000);

    assertThat(outcome(lotTimer(room, 25))).isEqualTo("accepted");
    advance(500);
    control(room, "resume");

    assertThat(Instant.parse(view(room).get("nextOpenAt").asText()))
        .isEqualTo(clock.instant().plusSeconds(3));
    advance(3);
    tick();
    assertThat(deadline(room)).isEqualTo(clock.instant().plusSeconds(25));
  }

  // ---- Adjourn and the resume lobby (AC-13) ---------------------------------------------

  @Test
  void aLotHeldByAnAdjournResumesOnItsOpeningValueAndTheNextLotUsesTheChange() {
    Room room = room(2, 6);
    goLive(room);
    advance(4);
    control(room, "adjourn", "resumeAt", clock.instant().plusSeconds(3600).toString());

    assertThat(outcome(lotTimer(room, 20))).isEqualTo("accepted");
    assertThat(view(room).get("phase").asText()).isEqualTo("adjourned");
    control(room, "resume_now");
    assertThat(view(room).get("phase").asText()).isEqualTo("resume_lobby");
    assertThat(outcome(lotTimer(room, 25))).isEqualTo("accepted");
    assertThat(outcome(control(room, "start_now"))).isEqualTo("accepted");

    assertThat(view(room).get("phase").asText()).isEqualTo("live");
    assertThat(deadline(room)).isEqualTo(clock.instant().plusSeconds(6));
    assertThat(outcome(bid(room, room.manager(0), 1, 20))).isEqualTo("accepted");
    assertThat(deadline(room)).isEqualTo(clock.instant().plusSeconds(10));
    advance(10);
    tick();
    advance(5);
    tick();
    assertThat(deadline(room)).isEqualTo(clock.instant().plusSeconds(25));
  }

  @Test
  void theFirstLotOpenedAfterAnAdjournFromAGapUsesTheNewValue() {
    Room room = room(2, 6);
    goLive(room);
    advance(10);
    tick();
    control(room, "adjourn", "resumeAt", clock.instant().plusSeconds(3600).toString());
    assertThat(outcome(lotTimer(room, 18))).isEqualTo("accepted");
    control(room, "resume_now");
    control(room, "start_now");

    advance(5);
    tick();

    assertThat(view(room).get("lot").get("no").asInt()).isEqualTo(2);
    assertThat(deadline(room)).isEqualTo(clock.instant().plusSeconds(18));
  }

  @Test
  void theControlIsRefusedOnceTheAuctionHasEnded() {
    Room room = room(2, 2);
    goLive(room);
    for (int lot = 1; lot <= 2; lot++) {
      advance(10);
      tick();
      advance(5);
      tick();
    }
    control(room, "end_auction");
    assertThat(view(room).get("phase").asText()).isEqualTo("ended");
    long seq = lastSeq(room);

    assertThat(outcome(lotTimer(room, 20))).isEqualTo("rejected:wrong_phase");

    assertThat(lastSeq(room)).isEqualTo(seq);
    assertThat(view(room).get("config").get("lotSeconds").asInt()).isEqualTo(10);
  }

  // ---- The log, the broadcast and the audit (AC-8, AC-9) --------------------------------

  @Test
  void theChangeIsInTheLogWhenItIsBroadcastAndEveryManagerSeesItInTheAudit() {
    Room room = room(2, 6);
    goLive(room);
    List<String> problems = new ArrayList<>();
    List<Long> seen = new ArrayList<>();
    doAnswer(
            call -> {
              List<AuctionEvent> sent = call.getArgument(1);
              for (AuctionEvent e : sent) {
                if (e.kind().value().equals("lot_timer_changed")) {
                  seen.add(e.seq());
                  Map<String, Object> stored =
                      jdbc.queryForMap(
                          "SELECT payload::text AS payload FROM auction_events"
                              + " WHERE room_id = ? AND seq = ?",
                          UUID.fromString(room.id()),
                          e.seq());
                  String payload = String.valueOf(stored.get("payload"));
                  if (!payload.contains("\"to\": 20") || !payload.contains("\"from\": 10")) {
                    problems.add("stored payload differs: " + payload);
                  }
                }
              }
              return call.callRealMethod();
            })
        .when(broadcaster)
        .events(any(), any(), any());

    assertThat(outcome(lotTimer(room, 20))).isEqualTo("accepted");

    assertThat(problems).isEmpty();
    assertThat(seen).hasSize(1);
    for (Person who : List.of(room.manager(0), room.manager(1), room.commissioner())) {
      var response = get(who, auction(room, "/audit?kind=admin"));
      assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
      JsonNode entry = null;
      for (JsonNode e : body(response).get("entries")) {
        if (e.get("kind").asText().equals("lot_timer_changed")) {
          entry = e;
        }
      }
      assertThat(entry).isNotNull();
      assertThat(entry.get("detail").get("from").asInt()).isEqualTo(10);
      assertThat(entry.get("detail").get("to").asInt()).isEqualTo(20);
      assertThat(entry.path("franchiseId").isMissingNode() || entry.path("franchiseId").isNull())
          .isTrue();
      assertThat(entry.toString()).doesNotContain(userId(room.commissioner()).toString());
    }
  }

  @Test
  void aNewTabAfterAChangeReadsTheValueInForceAndTheOpenLotsValueFromState() {
    Room room = room(2, 6);
    goLive(room);
    lotTimer(room, 20);

    JsonNode fresh = state(room, room.manager(1));

    assertThat(fresh.get("config").get("lotSeconds").asInt()).isEqualTo(20);
    assertThat(fresh.get("config").get("openLotSeconds").asInt()).isEqualTo(10);
    assertThat(fresh.get("config").get("nextLotNo").asInt()).isEqualTo(2);
    assertThat(fresh.get("config").has("openSeconds")).isFalse();
    assertThat(fresh.get("config").has("bidSeconds")).isFalse();
  }

  // ---- Arrival order and no-ops (AC-11) -------------------------------------------------

  @Test
  void twoSimultaneousChangesAreBothLoggedInArrivalOrderAndTheLaterOneStands() throws Exception {
    Room room = room(2, 6);
    goLive(room);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      CountDownLatch go = new CountDownLatch(1);
      List<Future<ResponseEntity<String>>> sent = new ArrayList<>();
      for (int seconds : new int[] {15, 20}) {
        sent.add(
            pool.submit(
                () -> {
                  go.await();
                  return lotTimer(room, seconds);
                }));
      }
      go.countDown();
      for (var f : sent) {
        assertThat(outcome(f.get())).isEqualTo("accepted");
      }
    } finally {
      pool.shutdownNow();
    }

    List<Map<String, Object>> rows =
        jdbc.queryForList(
            "SELECT seq, payload::text AS payload FROM auction_events"
                + " WHERE room_id = ? AND kind = 'lot_timer_changed' ORDER BY seq",
            UUID.fromString(room.id()));
    assertThat(rows).hasSize(2);
    JsonNode first = json.readTree(String.valueOf(rows.get(0).get("payload")));
    JsonNode second = json.readTree(String.valueOf(rows.get(1).get("payload")));
    assertThat(first.get("from").asInt()).isEqualTo(10);
    assertThat(second.get("from").asInt()).isEqualTo(first.get("to").asInt());
    assertThat(lotSeconds(room)).isEqualTo(second.get("to").asInt());
  }

  @Test
  void theValueAlreadyInForceWritesNoEventStoresUnchangedAndAResendGetsTheSameAnswer() {
    Room room = room(2, 6);
    goLive(room);
    long seq = lastSeq(room);
    UUID intent = UUID.randomUUID();

    var first = control(room, intent, "lot_timer", "seconds", 10);
    assertThat(outcome(first)).isEqualTo("rejected:unchanged");
    assertThat(lastSeq(room)).isEqualTo(seq);
    assertThat(rejectionCount(room)).isEqualTo(1);

    assertThat(outcome(lotTimer(room, 20))).isEqualTo("accepted");
    // The first answer stands even though 10 differs from the value in force now.
    var again = control(room, intent, "lot_timer", "seconds", 10);
    assertThat(outcome(again)).isEqualTo("rejected:unchanged");
    assertThat(rejectionCount(room)).isEqualTo(1);
    assertThat(eventCount(room, "lot_timer_changed")).isEqualTo(1);
    assertThat(lotSeconds(room)).isEqualTo(20);
  }
}
