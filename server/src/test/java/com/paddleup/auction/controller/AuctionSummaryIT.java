package com.paddleup.auction.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.paddleup.auction.AbstractAuctionIT;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * 19-auction-summary AC-1, AC-3, AC-4, AC-5 over real HTTP on the cricket pack: the summary of an
 * ended auction, and the Commissioner's two fixes with their log, audit and refusals.
 */
class AuctionSummaryIT extends AbstractAuctionIT {

  /**
   * Two managers, a pool of four players at base 20, squad of 2 to 3. Manager 0 buys lots 1 and 2,
   * lots 3 and 4 go unsold and the Commissioner ends the auction: manager 1 is two players short.
   */
  private Room ended(Map<String, Integer> roleMinimums) {
    Room room = room(2, 4);
    ObjectNode config =
        (ObjectNode) body(get(room.commissioner(), "/api/rooms/" + room.id())).get("config");
    config.put("squadMin", 2).put("squadMax", 3);
    ObjectNode minimums = config.putObject("roleMinimums");
    roleMinimums.forEach(minimums::put);
    var saved =
        put(
            room.commissioner(),
            "/api/rooms/" + room.id() + "/config",
            Map.of("version", configVersion(room.commissioner(), room.id()), "config", config));
    assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
    goLive(room);
    for (int lot = 1; lot <= 2; lot++) {
      assertThat(outcome(bid(room, room.manager(0), lot, 20))).isEqualTo("accepted");
      advance(10);
      tick();
      advance(5);
      tick();
    }
    for (int lot = 3; lot <= 4; lot++) {
      advance(20);
      tick();
      advance(5);
      tick();
    }
    assertThat(state(room, room.commissioner()).get("phase").asText()).isEqualTo("main_done");
    assertThat(outcome(control(room, "end_auction"))).isEqualTo("accepted");
    return room;
  }

  private ResponseEntity<String> summary(Room room, Person who) {
    return get(who, auction(room, "/summary"));
  }

  private JsonNode row(JsonNode summary, UUID franchise) {
    for (JsonNode f : summary.get("franchises")) {
      if (f.get("franchiseId").asText().equals(franchise.toString())) {
        return f;
      }
    }
    throw new AssertionError("no row for " + franchise);
  }

  private ResponseEntity<String> assign(
      Room room, Person who, UUID intent, UUID franchise, int lot) {
    return post(
        who,
        auction(room, "/summary/assignments"),
        Map.of("intentId", intent.toString(), "franchiseId", franchise.toString(), "lot", lot));
  }

  private ResponseEntity<String> waive(
      Room room, Person who, UUID intent, UUID franchise, String reason) {
    return post(
        who,
        auction(room, "/summary/waivers"),
        Map.of(
            "intentId", intent.toString(), "franchiseId", franchise.toString(), "reason", reason));
  }

  private JsonNode audit(Room room, String kind) {
    return body(get(room.manager(1), auction(room, "/audit?kind=" + kind)));
  }

  @Test
  void theSummaryIsRefusedBeforeTheAuctionEndsAndTo404ForNonMembers() {
    Room room = room(2, 4);
    assertThat(summary(room, room.commissioner()).getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    goLive(room);
    var live = summary(room, room.manager(0));
    assertThat(live.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(body(live).get("error").asText()).isEqualTo("not_ended");
    assertThat(summary(room, person()).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(summary(room, null).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void afterItEndsEveryMemberReadsEachFranchisesSquadSpendPurseAndUnmetMinimums() {
    Room room = ended(Map.of("WK", 1));
    var closedAt = clock.instant();

    for (Person who : new Person[] {room.manager(0), room.manager(1), room.commissioner()}) {
      var response = summary(room, who);
      assertThat(response.getStatusCode()).as(response.getBody()).isEqualTo(HttpStatus.OK);
      JsonNode s = body(response);
      assertThat(s.get("closedAt").asText()).isEqualTo(closedAt.toString());
      assertThat(s.get("lots").asInt()).isEqualTo(4);
      assertThat(s.get("sold").asInt()).isEqualTo(2);
      assertThat(s.get("unsold").asInt()).isEqualTo(2);
      assertThat(s.get("openFlags").asInt()).isEqualTo(2);

      JsonNode a = row(s, room.franchise(0));
      assertThat(a.get("squad").asInt()).isEqualTo(2);
      assertThat(a.get("spent").asLong()).isEqualTo(40);
      assertThat(a.get("purse").asLong()).isEqualTo(960);
      assertThat(a.get("flag").asText()).isEqualTo("open");
      assertThat(a.get("squadShort").asInt()).isZero();
      assertThat(a.get("roleNeeds").get(0).get("role").asText()).isEqualTo("WK");
      assertThat(a.get("roleNeeds").get(0).get("have").asInt()).isZero();
      assertThat(a.get("roleNeeds").get(0).get("min").asInt()).isEqualTo(1);
      // No unsold player is a WK: the flag cannot be filled, only waived.
      assertThat(a.get("fixes")).isEmpty();

      JsonNode b = row(s, room.franchise(1));
      assertThat(b.get("squad").asInt()).isZero();
      assertThat(b.get("purse").asLong()).isEqualTo(1000);
      assertThat(b.get("squadShort").asInt()).isEqualTo(2);
    }
  }

  @Test
  void aFranchiseWithEveryMinimumMetHasNoFlagAndNoFixes() {
    Room room = ended(Map.of());
    JsonNode a = row(body(summary(room, room.manager(1))), room.franchise(0));
    assertThat(a.get("flag").asText()).isEqualTo("none");
    assertThat(a.get("roleNeeds")).isEmpty();
    assertThat(a.get("fixes")).isEmpty();
    assertThat(a.has("waivedReason")).isFalse();
    JsonNode b = row(body(summary(room, room.manager(0))), room.franchise(1));
    assertThat(b.get("flag").asText()).isEqualTo("open");
    assertThat(b.get("fixes")).hasSize(2);
    assertThat(b.get("fixes").get(0).get("player").get("basePrice").asLong()).isEqualTo(20);
    assertThat(b.get("fixes").get(0).has("blocked")).isFalse();
  }

  @Test
  void anAssignAtBaseIsLoggedPaysFromThePurseAndClearsTheFlagOnceTheMinimumIsMet() {
    Room room = ended(Map.of());
    UUID intent = UUID.randomUUID();
    long seq = lastSeq(room);

    var first = assign(room, room.commissioner(), intent, room.franchise(1), 3);
    assertThat(outcome(first)).isEqualTo("accepted");
    assertThat(lastSeq(room)).isEqualTo(seq + 1);
    assertThat(eventCount(room, "flag_assigned")).isEqualTo(1);
    JsonNode afterOne = row(body(summary(room, room.manager(0))), room.franchise(1));
    assertThat(afterOne.get("squad").asInt()).isEqualTo(1);
    assertThat(afterOne.get("spent").asLong()).isEqualTo(20);
    assertThat(afterOne.get("purse").asLong()).isEqualTo(980);
    assertThat(afterOne.get("flag").asText()).isEqualTo("open");
    assertThat(afterOne.get("squadShort").asInt()).isEqualTo(1);
    assertThat(afterOne.get("fixes")).hasSize(1);

    // The same intent again is answered as before and changes nothing.
    var again = assign(room, room.commissioner(), intent, room.franchise(1), 3);
    assertThat(outcome(again)).isEqualTo("accepted");
    assertThat(body(again).get("seq").asLong()).isEqualTo(body(first).get("seq").asLong());
    assertThat(eventCount(room, "flag_assigned")).isEqualTo(1);
    // A fresh intent for the player who is gone is refused with no second change.
    assertThat(outcome(assign(room, room.commissioner(), UUID.randomUUID(), room.franchise(1), 3)))
        .isEqualTo("rejected:not_unsold");
    assertThat(eventCount(room, "flag_assigned")).isEqualTo(1);

    assertThat(outcome(assign(room, room.commissioner(), UUID.randomUUID(), room.franchise(1), 4)))
        .isEqualTo("accepted");
    JsonNode cleared = body(summary(room, room.manager(0)));
    assertThat(row(cleared, room.franchise(1)).get("flag").asText()).isEqualTo("none");
    assertThat(cleared.get("openFlags").asInt()).isZero();
    assertThat(cleared.get("unsold").asInt()).isZero();
    // Nothing is left to assign, and the flag is gone: stale requests are refused.
    assertThat(outcome(assign(room, room.commissioner(), UUID.randomUUID(), room.franchise(1), 4)))
        .isEqualTo("rejected:not_flagged");

    // Both fixes are in the audit log under admin, with the player and the price.
    JsonNode admin = audit(room, "admin").get("entries");
    int found = 0;
    for (JsonNode e : admin) {
      if (e.get("kind").asText().equals("flag_assigned")) {
        found++;
        assertThat(e.get("franchiseId").asText()).isEqualTo(room.franchise(1).toString());
        assertThat(e.get("detail").get("amount").asLong()).isEqualTo(20);
        assertThat(e.get("player").asText()).startsWith("Player ");
      }
    }
    assertThat(found).isEqualTo(2);
  }

  @Test
  void aWaiverNeedsAReasonAndTheFlagShowsAsWaivedAndNoLongerOpen() {
    Room room = ended(Map.of("WK", 1));
    UUID intent = UUID.randomUUID();

    assertThat(
            outcome(waive(room, room.commissioner(), UUID.randomUUID(), room.franchise(0), "  ")))
        .isEqualTo("rejected:reason_required");
    assertThat(
            outcome(
                waive(
                    room,
                    room.commissioner(),
                    UUID.randomUUID(),
                    room.franchise(0),
                    "x".repeat(141))))
        .isEqualTo("rejected:reason_too_long");
    assertThat(eventCount(room, "flag_waived")).isZero();

    long seq = lastSeq(room);
    var ok =
        waive(
            room, room.commissioner(), intent, room.franchise(0), "<i>No keepers</i> in the pool");
    assertThat(outcome(ok)).isEqualTo("accepted");
    assertThat(lastSeq(room)).isEqualTo(seq + 1);
    JsonNode s = body(summary(room, room.manager(1)));
    JsonNode a = row(s, room.franchise(0));
    assertThat(a.get("flag").asText()).isEqualTo("waived");
    assertThat(a.get("waivedReason").asText()).isEqualTo("No keepers in the pool");
    assertThat(a.get("fixes")).isEmpty();
    assertThat(s.get("openFlags").asInt()).isEqualTo(1);

    assertThat(outcome(waive(room, room.commissioner(), intent, room.franchise(0), "again")))
        .isEqualTo("accepted");
    assertThat(
            outcome(
                waive(room, room.commissioner(), UUID.randomUUID(), room.franchise(0), "again")))
        .isEqualTo("rejected:not_flagged");
    assertThat(eventCount(room, "flag_waived")).isEqualTo(1);

    JsonNode entry = null;
    for (JsonNode e : audit(room, "admin").get("entries")) {
      if (e.get("kind").asText().equals("flag_waived")) {
        entry = e;
      }
    }
    assertThat(entry).isNotNull();
    assertThat(entry.get("franchiseId").asText()).isEqualTo(room.franchise(0).toString());
    assertThat(entry.get("detail").get("reason").asText()).isEqualTo("No keepers in the pool");
    assertThat(entry.toString()).doesNotContain("actor");
  }

  @Test
  void onlyTheCommissionerMayFixAndOnlyAfterTheAuctionEnded() {
    Room room = ended(Map.of());
    long seq = lastSeq(room);

    assertThat(
            assign(room, room.manager(1), UUID.randomUUID(), room.franchise(1), 3).getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(
            waive(room, room.manager(1), UUID.randomUUID(), room.franchise(1), "reason")
                .getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(assign(room, person(), UUID.randomUUID(), room.franchise(1), 3).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(lastSeq(room)).isEqualTo(seq);

    Room live = room(2, 4);
    goLive(live);
    long liveSeq = lastSeq(live);
    var early = assign(live, live.commissioner(), UUID.randomUUID(), live.franchise(1), 2);
    assertThat(early.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(body(early).get("error").asText()).isEqualTo("not_ended");
    assertThat(
            waive(live, live.commissioner(), UUID.randomUUID(), live.franchise(1), "reason")
                .getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
    assertThat(lastSeq(live)).isEqualTo(liveSeq);
  }

  @Test
  void fixesCloseOnceAMatchHasPointsOrTheSeasonIsLive() {
    Room room = ended(Map.of());
    assertThat(body(summary(room, room.manager(0))).get("fixable").asBoolean()).isTrue();

    // A scored match: an assign now would credit the player with points from before the sale.
    jdbc.update(
        "INSERT INTO scoring_points (room_id, match_id, pool_player_id, total, lines,"
            + " rule_set_version, computed_at) VALUES (?, 'm1', ?, 12, '[]'::jsonb, 1, now())",
        UUID.fromString(room.id()),
        UUID.randomUUID());
    long seq = lastSeq(room);
    var late = assign(room, room.commissioner(), UUID.randomUUID(), room.franchise(1), 3);
    assertThat(late.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(body(late).get("error").asText()).isEqualTo("season_started");
    var lateWaive = waive(room, room.commissioner(), UUID.randomUUID(), room.franchise(1), "r");
    assertThat(body(lateWaive).get("error").asText()).isEqualTo("season_started");
    assertThat(lastSeq(room)).isEqualTo(seq);
    JsonNode closed = body(summary(room, room.manager(0)));
    assertThat(closed.get("fixable").asBoolean()).isFalse();
    assertThat(closed.get("openFlags").asInt()).isEqualTo(1);

    // A room moved to season live is closed even before any points land.
    Room live = ended(Map.of());
    jdbc.update("UPDATE rooms SET state = 'season_live' WHERE id = ?", UUID.fromString(live.id()));
    assertThat(body(summary(live, live.manager(0))).get("fixable").asBoolean()).isFalse();
    var refused = assign(live, live.commissioner(), UUID.randomUUID(), live.franchise(1), 3);
    assertThat(body(refused).get("error").asText()).isEqualTo("season_started");
  }

  @Test
  void theRequestBodyIsValidated() {
    Room room = ended(Map.of());
    var noLot =
        post(
            room.commissioner(),
            auction(room, "/summary/assignments"),
            Map.of(
                "intentId", UUID.randomUUID().toString(),
                "franchiseId", room.franchise(1).toString()));
    assertThat(noLot.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    var noReason =
        post(
            room.commissioner(),
            auction(room, "/summary/waivers"),
            Map.of("intentId", UUID.randomUUID().toString()));
    assertThat(noReason.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
  }
}
