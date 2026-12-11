package com.paddleup.auction.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.paddleup.PaddleUpApplication;
import com.paddleup.auction.AbstractAuctionIT;
import com.paddleup.support.MutableClock;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.boot.web.servlet.context.ServletWebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;

/**
 * AC-14, AC-17: a second application context on the same database is the restarted server. The
 * first context is left idle (its ticker is off), so only the new one writes.
 */
class AuctionRecoveryIT extends AbstractAuctionIT {

  @Autowired Environment env;

  /** A restarted server: its own context, port and clock, sharing the database. */
  private final class Server implements AutoCloseable {
    final ConfigurableApplicationContext ctx;
    final int port;
    final MutableClock clock = new MutableClock();
    final TestRestTemplate http;

    Server(Instant now) {
      clock.freeze(now);
      ctx =
          new SpringApplicationBuilder(PaddleUpApplication.class)
              .initializers(
                  (org.springframework.context.ApplicationContextInitializer<
                          org.springframework.context.support.GenericApplicationContext>)
                      context ->
                          context.registerBean(
                              "restartedClock",
                              MutableClock.class,
                              () -> clock,
                              bd -> bd.setPrimary(true)))
              .run(
                  "--server.port=0",
                  "--spring.datasource.url=" + env.getProperty("spring.datasource.url"),
                  "--spring.datasource.username=" + env.getProperty("spring.datasource.username"),
                  "--spring.datasource.password=" + env.getProperty("spring.datasource.password"),
                  "--paddleup.auction.tick=0",
                  "--paddleup.auction.recovery=true",
                  "--spring.main.allow-bean-definition-overriding=true",
                  "--logging.level.root=WARN");
      port = ((ServletWebServerApplicationContext) ctx).getWebServer().getPort();
      http = new TestRestTemplate();
    }

    JsonNode state(Room room, Person who) {
      var response = call(HttpMethod.GET, room, "", who, null);
      return body(response);
    }

    ResponseEntity<String> bid(Room room, Person who, UUID intent, int lot, long amount) {
      return call(
          HttpMethod.POST,
          room,
          "/bids",
          who,
          Map.of("intentId", intent.toString(), "lot", lot, "amount", amount));
    }

    ResponseEntity<String> schedule(Room room, Instant startsAt) {
      return call(
          HttpMethod.PUT,
          room,
          "/schedule",
          room.commissioner(),
          Map.of("startsAt", startsAt.toString()));
    }

    void tick() {
      ctx.getBean(AuctionTicker.class).tickAll();
    }

    ResponseEntity<String> control(Room room, UUID intent, String action) {
      return call(
          HttpMethod.POST,
          room,
          "/controls",
          room.commissioner(),
          Map.of("intentId", intent.toString(), "action", action));
    }

    ResponseEntity<String> lotTimer(Room room, int seconds) {
      return call(
          HttpMethod.POST,
          room,
          "/controls",
          room.commissioner(),
          Map.of(
              "intentId", UUID.randomUUID().toString(), "action", "lot_timer", "seconds", seconds));
    }

    private ResponseEntity<String> call(
        HttpMethod method, Room room, String path, Person who, Object payload) {
      var headers = new HttpHeaders();
      headers.add(HttpHeaders.COOKIE, who.cookie());
      headers.setContentType(MediaType.APPLICATION_JSON);
      return http.exchange(
          "http://localhost:" + port + "/api/rooms/" + room.id() + "/auction" + path,
          method,
          new HttpEntity<>(payload, headers),
          String.class);
    }

    @Override
    public void close() {
      ctx.close();
    }
  }

  private JsonNode withoutNow(JsonNode state) {
    var copy = state.deepCopy();
    ((com.fasterxml.jackson.databind.node.ObjectNode) copy).remove("serverNow");
    return copy;
  }

  @Test
  void aServerKilledMidLotComesBackWithTheSameLotPriceLeaderPursesAndSeq() {
    Room room = room(3, 6);
    goLive(room);
    UUID intent = UUID.randomUUID();
    bid(room, room.manager(0), intent, 1, 20);
    bid(room, room.manager(1), 1, 25);
    bid(room, room.manager(0), 1, 30);
    pass(room, room.manager(2), 1);
    advance(3);
    JsonNode before = state(room, room.commissioner());
    long seq = lastSeq(room);

    try (Server restarted = new Server(clock.instant())) {
      JsonNode after = restarted.state(room, room.commissioner());

      assertThat(withoutNow(after)).isEqualTo(withoutNow(before));
      assertThat(lastSeq(room)).isEqualTo(seq);
      assertThat(eventCount(room, "lot_resumed")).isZero();

      // The pre-restart intent still answers with its first outcome, and bidding goes on at seq +
      // 1.
      var resent = restarted.bid(room, room.manager(0), intent, 1, 20);
      assertThat(resent.getStatusCode().is2xxSuccessful()).as(resent.getBody()).isTrue();
      assertThat(body(resent).get("outcome").asText()).isEqualTo("accepted");
      assertThat(body(resent).get("seq").asLong()).isEqualTo(4);
      assertThat(lastSeq(room)).isEqualTo(seq);
      var next = restarted.bid(room, room.manager(1), UUID.randomUUID(), 1, 35);
      assertThat(body(next).get("seq").asLong()).isEqualTo(seq + 1);
    }
  }

  /** upcoming-lots AC-2: the list is rebuilt from the log, a skip and a re-open included. */
  @Test
  void aRestartRebuildsTheSameUpcomingListAfterASkipAndAReopen() {
    Room room = room(2, 6);
    goLive(room);
    bid(room, room.manager(0), 1, 20);
    advance(10);
    tick();
    advance(5);
    tick();
    assertThat(outcome(control(room, "reopen", "lot", 1, "reason", "Wrong player")))
        .isEqualTo("accepted");
    assertThat(outcome(control(room, "skip", "lot", 2))).isEqualTo("accepted");
    JsonNode before = state(room, room.commissioner());
    assertThat(before.get("upcoming")).isNotEmpty();
    assertThat(before.get("upcoming").get(0).get("no").asInt()).isEqualTo(7);

    try (Server restarted = new Server(clock.instant())) {
      JsonNode after = restarted.state(room, room.commissioner());

      assertThat(after.get("upcoming")).isEqualTo(before.get("upcoming"));
      assertThat(after.get("upcomingLastSet")).isEqualTo(before.get("upcomingLastSet"));
    }
  }

  @Test
  void aRejectedIntentKeepsItsFirstAnswerAcrossARestartEvenWhenItWouldNowBeAccepted() {
    Room room = room(2, 6);
    goLive(room);
    UUID early = UUID.randomUUID();
    // Rejected: the first bid must be the base price, 20.
    assertThat(outcome(bid(room, room.manager(1), early, 1, 25))).isEqualTo("rejected:outbid");
    bid(room, room.manager(0), 1, 20);
    long seq = lastSeq(room);

    try (Server restarted = new Server(clock.instant())) {
      // 25 is the right amount now, so a fresh decision would accept it.
      var resent = restarted.bid(room, room.manager(1), early, 1, 25);

      assertThat(outcome(resent)).isEqualTo("rejected:outbid");
      assertThat(lastSeq(room)).isEqualTo(seq);
    }
  }

  /**
   * 19-auction-summary AC-5: an assign and a waive are in the log, so a restarted server rebuilds
   * the same summary, and the intent ids they were sent with still answer with their first outcome.
   */
  @Test
  void anAssignAndAWaiveSurviveARestartAndTheirIntentsStillAnswer() {
    Room room = room(3, 3);
    ObjectNode config =
        (ObjectNode) body(get(room.commissioner(), "/api/rooms/" + room.id())).get("config");
    config.put("squadMin", 1).put("squadMax", 2);
    var saved =
        put(
            room.commissioner(),
            "/api/rooms/" + room.id() + "/config",
            Map.of("version", configVersion(room.commissioner(), room.id()), "config", config));
    assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
    goLive(room);
    // Manager 0 buys lot 1; lots 2 and 3 go unsold; managers 1 and 2 hold nobody.
    assertThat(outcome(bid(room, room.manager(0), 1, 20))).isEqualTo("accepted");
    for (int lot = 1; lot <= 3; lot++) {
      advance(lot == 1 ? 10 : 20);
      tick();
      advance(5);
      tick();
    }
    assertThat(outcome(control(room, "end_auction"))).isEqualTo("accepted");
    UUID assignIntent = UUID.randomUUID();
    UUID waiveIntent = UUID.randomUUID();
    var assigned =
        post(
            room.commissioner(),
            auction(room, "/summary/assignments"),
            Map.of(
                "intentId",
                assignIntent.toString(),
                "franchiseId",
                room.franchise(1).toString(),
                "lot",
                2));
    assertThat(outcome(assigned)).isEqualTo("accepted");
    var waived =
        post(
            room.commissioner(),
            auction(room, "/summary/waivers"),
            Map.of(
                "intentId",
                waiveIntent.toString(),
                "franchiseId",
                room.franchise(2).toString(),
                "reason",
                "Away for the season"));
    assertThat(outcome(waived)).isEqualTo("accepted");
    JsonNode before = body(get(room.manager(0), auction(room, "/summary")));
    long seq = lastSeq(room);
    assertThat(before.get("openFlags").asInt()).isZero();

    try (Server restarted = new Server(clock.instant())) {
      var response = restarted.call(HttpMethod.GET, room, "/summary", room.manager(2), null);
      assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
      assertThat(body(response)).isEqualTo(before);
      assertThat(lastSeq(room)).isEqualTo(seq);

      var resent =
          restarted.call(
              HttpMethod.POST,
              room,
              "/summary/assignments",
              room.commissioner(),
              Map.of(
                  "intentId",
                  assignIntent.toString(),
                  "franchiseId",
                  room.franchise(1).toString(),
                  "lot",
                  2));
      assertThat(outcome(resent)).isEqualTo("accepted");
      assertThat(body(resent).get("seq").asLong()).isEqualTo(body(assigned).get("seq").asLong());
      assertThat(lastSeq(room)).isEqualTo(seq);
      var stale =
          restarted.call(
              HttpMethod.POST,
              room,
              "/summary/waivers",
              room.commissioner(),
              Map.of(
                  "intentId",
                  UUID.randomUUID().toString(),
                  "franchiseId",
                  room.franchise(2).toString(),
                  "reason",
                  "again"));
      assertThat(outcome(stale)).isEqualTo("rejected:not_flagged");
      assertThat(lastSeq(room)).isEqualTo(seq);
    }
  }

  @Test
  void aRoomWhoseLogCannotBeReplayedDoesNotStopTheServerOrTheOtherRooms() {
    Room broken = room(2, 6);
    goLive(broken);
    Room healthy = room(2, 6);
    goLive(healthy);
    bid(healthy, healthy.manager(0), 1, 20);
    // Damage the broken room: a lot card its log refers to is gone (the tables are append-only,
    // so the guard trigger is lifted for this one statement).
    jdbc.execute("ALTER TABLE auction_lots DISABLE TRIGGER auction_lots_no_update_delete");
    try {
      jdbc.update(
          "DELETE FROM auction_lots WHERE room_id = ? AND lot_no = 1",
          UUID.fromString(broken.id()));
    } finally {
      jdbc.execute("ALTER TABLE auction_lots ENABLE TRIGGER auction_lots_no_update_delete");
    }

    try (Server restarted = new Server(clock.instant())) {
      JsonNode state = restarted.state(healthy, healthy.commissioner());

      assertThat(state.get("phase").asText()).isEqualTo("live");
      assertThat(state.get("currentBid").asLong()).isEqualTo(20);
    } finally {
      // Keep the damaged room out of every later restart in this shared database.
      jdbc.update(
          "UPDATE auctions SET phase = 'ended' WHERE room_id = ?", UUID.fromString(broken.id()));
    }
  }

  @Test
  void aDeadlinePassedInDowntimeLogsAResumeAndGivesAFreshTBidOnce() {
    Room room = room(2, 6);
    goLive(room);
    bid(room, room.manager(0), 1, 20);
    JsonNode before = state(room, room.commissioner());
    long seq = lastSeq(room);
    Instant later = T0.plusSeconds(500);

    try (Server restarted = new Server(later)) {
      JsonNode after = restarted.state(room, room.commissioner());

      assertThat(eventCount(room, "lot_resumed")).isEqualTo(1);
      assertThat(lastSeq(room)).isEqualTo(seq + 1);
      assertThat(after.get("deadline").asText()).isEqualTo(later.plusSeconds(10).toString());
      assertThat(after.get("currentBid").asLong()).isEqualTo(20);
      assertThat(after.get("leaderFranchiseId")).isEqualTo(before.get("leaderFranchiseId"));
      assertThat(after.get("lotOpen").asBoolean()).isTrue();
      assertThat(eventCount(room, "lot_sold")).isZero();
    }
    // A second restart a moment later finds the lot within its fresh deadline: nothing new.
    try (Server again = new Server(later.plusSeconds(2))) {
      assertThat(again.state(room, room.commissioner()).get("lastSeq").asLong()).isEqualTo(seq + 1);
      assertThat(eventCount(room, "lot_resumed")).isEqualTo(1);
    }
  }

  @Test
  void aLateFirstRequestAfterBootResumesTheLotBeforeItIsJudged() {
    Room room = room(2, 6);
    goLive(room);
    bid(room, room.manager(0), 1, 20);

    try (Server restarted = new Server(T0.plusSeconds(500))) {
      var late = restarted.bid(room, room.manager(1), UUID.randomUUID(), 1, 25);

      assertThat(body(late).get("outcome").asText()).isEqualTo("accepted");
      assertThat(eventCount(room, "lot_resumed")).isEqualTo(1);
      assertThat(eventCount(room, "lot_sold")).isZero();
    }
  }

  @Test
  void theLobbyAndTheGapResume() {
    Room lobby = room(2, 6);
    clock.freeze(T0.minusSeconds(600));
    schedule(lobby, T0.plusSeconds(13));
    Room gap = room(2, 6);
    goLive(gap);
    bid(gap, gap.manager(0), 1, 20);
    advance(10);
    tick();
    JsonNode inGap = state(gap, gap.commissioner());
    assertThat(inGap.get("lotOpen").asBoolean()).isFalse();

    try (Server restarted = new Server(T0.plusSeconds(11))) {
      // Lobby: kept, start not yet reached.
      JsonNode lobbyState = restarted.state(lobby, lobby.commissioner());
      assertThat(lobbyState.get("phase").asText()).isEqualTo("scheduled");
      assertThat(lobbyState.get("startsAt").asText()).isEqualTo(T0.plusSeconds(13).toString());
      // Gap: continues, the next lot has not opened yet.
      assertThat(withoutNow(restarted.state(gap, gap.commissioner()))).isEqualTo(withoutNow(inGap));

      restarted.clock.freeze(T0.plusSeconds(15));
      restarted.tick();
      JsonNode opened = restarted.state(gap, gap.commissioner());
      assertThat(opened.get("lot").get("no").asInt()).isEqualTo(2);
      assertThat(opened.get("lotOpen").asBoolean()).isTrue();
      assertThat(opened.get("lastResult").get("amount").asLong()).isEqualTo(20);
      // The lobby goes live at its start instant on the new server.
      restarted.clock.freeze(T0.plusSeconds(15));
      restarted.tick();
      assertThat(restarted.state(lobby, lobby.commissioner()).get("phase").asText())
          .isEqualTo("live");
    }
  }

  /** Lot timer AC-10: the lot keeps its opening value across a restart; the next lot is new. */
  @Test
  void aChangeDuringAnOpenLotThenARestartResumesTheLotOnItsOpeningValueAndTheNextOnTheNew() {
    Room room = room(2, 6);
    goLive(room);
    advance(2);
    assertThat(outcome(control(room, "lot_timer", "seconds", 20))).isEqualTo("accepted");
    long seq = lastSeq(room);

    // The server is down past the lot's deadline.
    try (Server restarted = new Server(T0.plusSeconds(500))) {
      JsonNode state = restarted.state(room, room.commissioner());
      assertThat(state.get("config").get("lotSeconds").asInt()).isEqualTo(20);
      assertThat(state.get("config").get("openLotSeconds").asInt()).isEqualTo(10);
      assertThat(state.get("lot").get("no").asInt()).isEqualTo(1);
      assertThat(state.get("deadline").asText()).isEqualTo(T0.plusSeconds(510).toString());
      assertThat(eventCount(room, "lot_resumed")).isEqualTo(1);
      assertThat(lastSeq(room)).isEqualTo(seq + 1);

      var bid = restarted.bid(room, room.manager(0), UUID.randomUUID(), 1, 20);
      assertThat(outcome(bid)).isEqualTo("accepted");
      restarted.clock.freeze(T0.plusSeconds(500 + 10));
      restarted.tick();
      restarted.clock.freeze(T0.plusSeconds(500 + 15));
      restarted.tick();
      JsonNode next = restarted.state(room, room.commissioner());
      assertThat(next.get("lot").get("no").asInt()).isEqualTo(2);
      assertThat(next.get("deadline").asText()).isEqualTo(T0.plusSeconds(500 + 15 + 20).toString());
    }
  }

  @Test
  void aRestartWithNoChangeKeepsTheValueAndAChangeSurvivesWithoutAnOpenLotDeadlineMove() {
    Room room = room(2, 6);
    goLive(room);
    JsonNode before = state(room, room.commissioner());

    try (Server restarted = new Server(clock.instant())) {
      JsonNode after = restarted.state(room, room.commissioner());
      assertThat(after.get("config")).isEqualTo(before.get("config"));
      assertThat(after.get("config").get("lotSeconds").asInt()).isEqualTo(10);
      assertThat(eventCount(room, "lot_timer_changed")).isZero();
      assertThat(outcome(restarted.lotTimer(room, 12))).isEqualTo("accepted");
    }
    try (Server again = new Server(clock.instant())) {
      JsonNode after = again.state(room, room.commissioner());
      assertThat(after.get("config").get("lotSeconds").asInt()).isEqualTo(12);
      assertThat(after.get("config").get("openLotSeconds").asInt()).isEqualTo(10);
      assertThat(after.get("deadline").asText()).isEqualTo(before.get("deadline").asText());
    }
  }

  @Test
  void aStartPassedInDowntimeGoesLive() {
    Room room = room(2, 6);
    clock.freeze(T0.minusSeconds(60));
    schedule(room, T0);

    try (Server restarted = new Server(T0.plusSeconds(30))) {
      JsonNode state = restarted.state(room, room.commissioner());

      assertThat(state.get("phase").asText()).isEqualTo("live");
      assertThat(state.get("lot").get("no").asInt()).isEqualTo(1);
      assertThat(state.get("deadline").asText()).isEqualTo(T0.plusSeconds(40).toString());
      assertThat(eventCount(room, "auction_started")).isEqualTo(1);
    }
  }

  @Test
  void aStartPassedInDowntimeIsRefusedOnceAndStaysRefusedAcrossAnotherRestart() {
    Room room = room(2, 6);
    clock.freeze(T0.minusSeconds(60));
    schedule(room, T0);
    replacePool(room.id(), 1, 20);

    try (Server first = new Server(T0.plusSeconds(30))) {
      JsonNode state = first.state(room, room.commissioner());
      assertThat(state.get("phase").asText()).isEqualTo("scheduled");
      assertThat(state.get("startRefusal").asText()).contains("1 player");
      assertThat(eventCount(room, "start_refused")).isEqualTo(1);
    }
    try (Server second = new Server(T0.plusSeconds(90))) {
      second.tick();
      JsonNode state = second.state(room, room.commissioner());
      assertThat(state.get("startRefusal").asText()).contains("1 player");
      assertThat(eventCount(room, "start_refused")).isEqualTo(1);
      assertThat(eventCount(room, "auction_started")).isZero();

      // The fix and a reschedule still bring it live.
      replacePool(room.id(), 6, 20);
      assertThat(second.schedule(room, T0.plusSeconds(120)).getStatusCode().is2xxSuccessful())
          .isTrue();
      second.clock.freeze(T0.plusSeconds(120));
      second.tick();
      assertThat(second.state(room, room.commissioner()).get("phase").asText()).isEqualTo("live");
    }
  }

  /**
   * AC-4: the squad rules are frozen in the go-live event. A room edit after go-live (made straight
   * in the database, since REST refuses it) and a restart change no decision.
   */
  @Test
  void theSquadRulesAreFrozenAtGoLiveSoARoomEditAndARestartChangeNoDecision() {
    Room room = room(2, 6);
    ObjectNode config =
        (ObjectNode) body(get(room.commissioner(), "/api/rooms/" + room.id())).get("config");
    // Winning a lot at 20 leaves 39, but two more players at 20 each need 40.
    config.put("purse", 59).put("squadMin", 3);
    var saved =
        put(
            room.commissioner(),
            "/api/rooms/" + room.id() + "/config",
            Map.of("version", configVersion(room.commissioner(), room.id()), "config", config));
    assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
    goLive(room);
    JsonNode snapshot = events(room, room.commissioner(), 0).get("events").get(1).get("payload");
    assertThat(snapshot.get("squad").get("min").asInt()).isEqualTo(3);
    assertThat(snapshot.get("squad").get("max").asInt()).isEqualTo(5);
    assertThat(outcome(bid(room, room.manager(0), 1, 20))).isEqualTo("rejected:reserve");

    // The Commissioner "edits" the room after go-live: no squad minimum, a big purse.
    jdbc.update(
        "UPDATE rooms SET config = jsonb_set(jsonb_set(config, '{squadMin}', '1'),"
            + " '{purse}', '100000') WHERE id = ?",
        UUID.fromString(room.id()));

    assertThat(outcome(bid(room, room.manager(1), 1, 20))).isEqualTo("rejected:reserve");
    try (Server restarted = new Server(clock.instant())) {
      var again = restarted.bid(room, room.manager(0), UUID.randomUUID(), 1, 20);
      assertThat(outcome(again)).isEqualTo("rejected:reserve");
    }
  }

  // ---- AC-1: the control phases come back from the log ----

  /** Puts a fresh room in the named phase and returns it. */
  private Room inPhase(String phase) {
    Room room = room(2, 3);
    if (phase.equals("scheduled")) {
      clock.freeze(T0.minusSeconds(60));
      schedule(room, T0);
      return room;
    }
    goLive(room);
    if (phase.equals("live")) {
      bid(room, room.manager(0), 1, 20);
      advance(3);
      return room;
    }
    if (phase.equals("main_done") || phase.equals("nominating")) {
      for (int lot = 1; lot <= 3; lot++) {
        advance(20);
        tick();
        advance(5);
        tick();
      }
      if (phase.equals("nominating")) {
        control(room, "open_round");
        picks(room, room.manager(0), java.util.List.of(2, 3));
        picks(room, room.manager(1), java.util.List.of(3));
      }
      return room;
    }
    bid(room, room.manager(0), 1, 20);
    advance(3);
    if (phase.equals("paused")) {
      control(room, "pause");
      return room;
    }
    control(room, "adjourn", "resumeAt", clock.instant().plusSeconds(3600).toString());
    if (phase.equals("resume_lobby")) {
      control(room, "resume_now");
    }
    return room;
  }

  @Test
  void aRestartInEveryControlPhaseKeepsPhaseLotTimeOrHeldTimeAndPicks() {
    for (String phase :
        new String[] {
          "scheduled", "live", "paused", "adjourned", "resume_lobby", "main_done", "nominating"
        }) {
      Room room = inPhase(phase);
      JsonNode before = state(room, room.commissioner());
      long seq = lastSeq(room);
      assertThat(before.get("phase").asText()).as(phase).isEqualTo(phase);

      try (Server restarted = new Server(clock.instant())) {
        JsonNode after = restarted.state(room, room.commissioner());

        assertThat(withoutNow(after)).as(phase).isEqualTo(withoutNow(before));
        assertThat(lastSeq(room)).as(phase).isEqualTo(seq);
        if (phase.equals("paused") || phase.equals("adjourned")) {
          assertThat(after.get("heldMs").asLong()).as(phase).isEqualTo(7000);
        }
        if (phase.equals("nominating")) {
          assertThat(after.get("pickCounts")).as(phase).hasSize(2);
        }
      }
    }
  }

  @Test
  void aRestartDuringTheAcceleratedRoundKeepsPositionSizeAndPickCount() {
    Room room = inPhase("nominating");
    control(room, "end_round");
    JsonNode before = state(room, room.commissioner());
    // Lot 3 has two picks, lot 2 one: the round plays 3 first.
    assertThat(before.get("accelPosition").asInt()).isEqualTo(1);
    assertThat(before.get("accelSize").asInt()).isEqualTo(2);
    assertThat(before.get("lotPicks").asInt()).isEqualTo(2);

    try (Server restarted = new Server(clock.instant())) {
      JsonNode after = restarted.state(room, room.commissioner());

      assertThat(withoutNow(after)).isEqualTo(withoutNow(before));
      assertThat(after.get("accelPosition").asInt()).isEqualTo(1);
      assertThat(after.get("accelSize").asInt()).isEqualTo(2);
      assertThat(after.get("lotPicks").asInt()).isEqualTo(2);
    }
  }

  @Test
  void anAdjournedAuctionStaysLockedAcrossARestartAndItsTimePassingOpensOnlyTheLobby() {
    Room room = inPhase("adjourned");

    try (Server restarted = new Server(clock.instant())) {
      var refused = restarted.bid(room, room.manager(1), UUID.randomUUID(), 1, 25);
      assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
      assertThat(body(refused).get("error").asText()).isEqualTo("adjourned");
      restarted.tick();
      assertThat(restarted.state(room, room.commissioner()).get("phase").asText())
          .isEqualTo("adjourned");
      assertThat(eventCount(room, "resumed")).isZero();
    }

    // The server was down past the resume time: the lobby opens, the lot does not.
    try (Server late = new Server(clock.instant().plusSeconds(86_400))) {
      late.tick();
      JsonNode lobby = late.state(room, room.commissioner());
      assertThat(lobby.get("phase").asText()).isEqualTo("resume_lobby");
      assertThat(lobby.get("heldMs").asLong()).isEqualTo(7000);
      assertThat(eventCount(room, "resumed")).isZero();
      assertThat(late.control(room, UUID.randomUUID(), "pause").getStatusCode())
          .isEqualTo(HttpStatus.OK);
    }
  }
}
