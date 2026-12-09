package com.paddleup.auction.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.paddleup.auction.RetentionSupport;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;

/**
 * AC-15, AC-18: the stub football pack, with its own tags, slabs and currency, runs a retention
 * window and right-to-match lots to settled with no change to the engine. A returning franchise
 * keeps a player and is offered the match on another; a new franchise holds no card; a player no
 * previous squad held sells with no offer.
 */
@TestPropertySource(properties = "paddleup.packs.dir=src/test/resources/packs/stub")
class RetentionStubPackIT extends RetentionSupport {

  private static String csv() {
    var rows = new StringBuilder("name,country,role,tags,base_price,set,provider_id\n");
    String[] roles = {"gk", "def", "mid", "fwd"};
    String[] sets = {"Keepers", "Defence", "Midfield", "Attack"};
    for (int i = 0; i < 20; i++) {
      rows.append("Fake ")
          .append(i + 1)
          .append(",Spain,")
          .append(roles[i % 4])
          .append(",")
          .append(i % 2 == 0 ? "local" : "foreign")
          .append(",")
          .append(300_000 + (i % 5) * 100_000L)
          .append(",")
          .append(sets[i / 5])
          .append(",\n");
    }
    return rows.toString();
  }

  private UUID player(Room room, String name) {
    return jdbc.queryForObject(
        "SELECT id FROM room_pool_players WHERE room_id = ? AND name = ?",
        UUID.class,
        UUID.fromString(room.id()),
        name);
  }

  private long purse(JsonNode state, UUID franchise) {
    for (JsonNode s : state.get("standings")) {
      if (s.get("franchiseId").asText().equals(franchise.toString())) {
        return s.get("purse").asLong();
      }
    }
    throw new AssertionError("no standing");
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

  private void bidAtBase(Room room, int manager) {
    JsonNode s = state(room, room.commissioner());
    int lot = s.get("lot").get("no").asInt();
    long base = s.get("lot").get("basePrice").asLong();
    assertThat(outcome(bid(room, room.manager(manager), lot, base))).isEqualTo("accepted");
  }

  @Test
  void aWindowAndRtmLotsRunToSettledOnTheSecondPackWithNoEngineChange() throws Exception {
    assertThat(importSeason("stub-football", csv()).imported()).isEqualTo(20);
    Person commissioner = person();
    String roomId = createRoom(commissioner, "stub-football", "standard");
    Person a = insertManager(roomId, "crimson");
    Person b = insertManager(roomId, "sky");
    Person c = insertManager(roomId, "amber");
    ObjectNode config = (ObjectNode) body(get(commissioner, "/api/rooms/" + roomId)).get("config");
    config.put("squadMin", 2).put("squadMax", 20);
    config.putObject("roleMinimums");
    config.putObject("categoryQuotas").put("foreign-cap", 20);
    assertThat(
            put(
                    commissioner,
                    "/api/rooms/" + roomId + "/config",
                    Map.of("version", 1, "config", config))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    Room room =
        new Room(
            roomId,
            commissioner,
            List.of(a, b, c),
            List.of(
                UUID.fromString(
                    jdbc.queryForObject(
                        "SELECT id::text FROM franchises WHERE room_id = ? AND owner_user_id = ?",
                        String.class,
                        UUID.fromString(roomId),
                        userId(a))),
                UUID.fromString(
                    jdbc.queryForObject(
                        "SELECT id::text FROM franchises WHERE room_id = ? AND owner_user_id = ?",
                        String.class,
                        UUID.fromString(roomId),
                        userId(b))),
                UUID.fromString(
                    jdbc.queryForObject(
                        "SELECT id::text FROM franchises WHERE room_id = ? AND owner_user_id = ?",
                        String.class,
                        UUID.fromString(roomId),
                        userId(c)))));
    // A held Fake 1 (local), Fake 2 (foreign) and Fake 3 (local); B held Fake 4 (foreign).
    previous(
        room,
        0,
        List.of(player(room, "Fake 1"), player(room, "Fake 2"), player(room, "Fake 3")),
        0);
    previous(room, 1, List.of(player(room, "Fake 4")), 0);

    // The preset's default mode (continue) is used when the request names none.
    clock.freeze(T0.minusSeconds(3600));
    var scheduled =
        put(
            commissioner,
            auction(room, "/schedule"),
            Map.of("startsAt", T0.toString(), "retentionCloseAt", T0.minusSeconds(600).toString()));
    assertThat(scheduled.getStatusCode()).as(scheduled.getBody()).isEqualTo(HttpStatus.OK);
    assertThat(body(scheduled).get("retentionMode").asText()).isEqualTo("continue");

    // A keeps Fake 1: a slab of 3 000 000 for its first local pick. The new franchise has no squad.
    assertThat(outcome(retain(room, a, List.of(player(room, "Fake 1"))))).isEqualTo("accepted");
    assertThat(outcome(retain(room, c, List.of()))).isEqualTo("rejected:no_previous_squad");
    JsonNode mine = state(room, a).get("retention").get("mine");
    assertThat(mine.get("cost").asLong()).isEqualTo(3_000_000);
    assertThat(mine.get("cards").asInt()).isEqualTo(1);
    clock.freeze(T0.minusSeconds(600));
    tick();
    clock.freeze(T0);
    tick();

    JsonNode live = state(room, commissioner);
    assertThat(live.get("phase").asText()).isEqualTo("live");
    long start = config.get("purse").asLong();
    assertThat(purse(live, room.franchise(0))).isEqualTo(start - 3_000_000);
    assertThat(live.get("lot").get("name").asText()).isEqualTo("Fake 2");

    // Lot 1, Fake 2 (foreign): B wins it, A (a card, a free foreign slot) is offered and matches.
    bidAtBase(room, 1);
    advance(10);
    tick();
    assertThat(state(room, commissioner).get("rtm").get("step").asText()).isEqualTo("offer");
    assertThat(outcome(rtm(room, a, 1, "invoke", null))).isEqualTo("accepted");
    assertThat(outcome(rtm(room, b, 1, "hold", null))).isEqualTo("accepted");
    assertThat(outcome(rtm(room, a, 1, "match", null))).isEqualTo("accepted");
    JsonNode afterOne = state(room, commissioner);
    assertThat(holds(afterOne, room.franchise(0), player(room, "Fake 2"))).isTrue();
    assertThat(purse(afterOne, room.franchise(0)))
        .isEqualTo(start - 3_000_000 - live.get("lot").get("basePrice").asLong());
    assertThat(purse(afterOne, room.franchise(1))).isEqualTo(start);

    // Lot 2, Fake 3 (local): A's only local slot is used, so C wins it with no offer.
    advance(5);
    tick();
    assertThat(state(room, commissioner).get("lot").get("name").asText()).isEqualTo("Fake 3");
    bidAtBase(room, 2);
    advance(10);
    tick();
    assertThat(state(room, commissioner).has("rtm")).isFalse();
    assertThat(holds(state(room, commissioner), room.franchise(2), player(room, "Fake 3")))
        .isTrue();

    // Lot 3, Fake 4 (foreign, B's): A wins it, B is offered and passes; it sells to A.
    advance(5);
    tick();
    assertThat(state(room, commissioner).get("lot").get("name").asText()).isEqualTo("Fake 4");
    bidAtBase(room, 0);
    advance(10);
    tick();
    assertThat(state(room, commissioner).get("rtm").get("rtmFranchiseId").asText())
        .isEqualTo(room.franchise(1).toString());
    assertThat(outcome(rtm(room, b, 3, "pass", null))).isEqualTo("accepted");
    assertThat(holds(state(room, commissioner), room.franchise(0), player(room, "Fake 4")))
        .isTrue();

    // Lot 4, Fake 5: no previous squad held it, so nobody is offered it.
    advance(5);
    tick();
    bidAtBase(room, 1);
    advance(10);
    tick();
    JsonNode end = state(room, commissioner);
    assertThat(end.has("rtm")).isFalse();
    assertThat(eventCount(room, "rtm_offered")).isEqualTo(2);
    assertThat(eventCount(room, "rtm_matched")).isEqualTo(1);
    assertThat(eventCount(room, "lot_sold")).isEqualTo(4);
    assertRestartRestores(room);
  }
}
