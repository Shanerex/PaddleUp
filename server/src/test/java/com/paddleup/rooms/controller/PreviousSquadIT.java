package com.paddleup.rooms.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.paddleup.auction.AbstractAuctionIT;
import com.paddleup.rooms.service.PreviousSquadService;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

/** AC-1, AC-2, AC-6: previous squads, cost mode and retention settings until a schedule. */
class PreviousSquadIT extends AbstractAuctionIT {

  private String url(Room room) {
    return "/api/rooms/" + room.id() + "/previous-squads";
  }

  private List<UUID> poolIds(Room room, int n) {
    return jdbc.queryForList(
        "SELECT id FROM room_pool_players WHERE room_id = ? ORDER BY position LIMIT ?",
        UUID.class,
        UUID.fromString(room.id()),
        n);
  }

  private Map<String, Object> squad(List<UUID> ids) {
    List<Map<String, Object>> players = new ArrayList<>();
    ids.forEach(id -> players.add(Map.of("playerId", id.toString())));
    return Map.of("players", players);
  }

  private int logCount(Room room, String kind) {
    return jdbc.queryForObject(
        "SELECT count(*) FROM room_log WHERE room_id = ? AND kind = ?",
        Integer.class,
        UUID.fromString(room.id()),
        kind);
  }

  @Test
  void theCommissionerAssignsAPreviousSquadAndEachSaveIsLogged() {
    Room room = room(2, 8);
    List<UUID> ids = poolIds(room, 4);

    var saved =
        put(room.commissioner(), url(room) + "/" + room.franchise(0), squad(ids.subList(0, 3)));

    assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
    JsonNode franchises = body(saved).get("franchises");
    assertThat(franchises.get(0).get("franchiseId").asText())
        .isEqualTo(room.franchise(0).toString());
    assertThat(franchises.get(0).get("players")).hasSize(3);
    assertThat(franchises.get(1).get("players")).isEmpty();
    assertThat(body(saved).get("editable").asBoolean()).isTrue();
    assertThat(body(saved).get("costMode").asText()).isEqualTo("slab");
    assertThat(logCount(room, "retention_squad_saved")).isEqualTo(1);

    // A second save replaces the first and adds its own entry.
    put(room.commissioner(), url(room) + "/" + room.franchise(0), squad(ids.subList(1, 2)));
    var listed = get(room.commissioner(), url(room));
    assertThat(body(listed).get("franchises").get(0).get("players")).hasSize(1);
    assertThat(logCount(room, "retention_squad_saved")).isEqualTo(2);
  }

  @Test
  void aManagerOrAnOutsiderCannotAssignAndAMissingFranchiseOrPlayerIsRefused() {
    Room room = room(2, 8);
    List<UUID> ids = poolIds(room, 2);
    String path = url(room) + "/" + room.franchise(0);

    assertThat(put(room.manager(0), path, squad(ids)).getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(put(person(), path, squad(ids)).getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(get(room.manager(0), url(room)).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);

    var notFranchise = put(room.commissioner(), url(room) + "/" + UUID.randomUUID(), squad(ids));
    assertThat(notFranchise.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    var notInPool = put(room.commissioner(), path, squad(List.of(UUID.randomUUID())));
    assertThat(notInPool.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
    assertThat(logCount(room, "retention_squad_saved")).isZero();
  }

  @Test
  void aPlayerBelongsToOneFranchiseOnly() {
    Room room = room(2, 8);
    List<UUID> ids = poolIds(room, 2);
    put(room.commissioner(), url(room) + "/" + room.franchise(0), squad(ids));

    var clash =
        put(room.commissioner(), url(room) + "/" + room.franchise(1), squad(ids.subList(0, 1)));

    assertThat(clash.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(logCount(room, "retention_squad_saved")).isEqualTo(1);
  }

  @Test
  void customCostsMayStayUnsetButAreRangeCheckedAndStoredWithTheSquad() {
    Room room = room(2, 8);
    ObjectNode config =
        (ObjectNode) body(get(room.commissioner(), "/api/rooms/" + room.id())).get("config");
    ((ObjectNode) config.get("retention")).put("costMode", "custom");
    assertThat(
            put(
                    room.commissioner(),
                    "/api/rooms/" + room.id() + "/config",
                    Map.of(
                        "version", configVersion(room.commissioner(), room.id()), "config", config))
                .getStatusCode())
        .isEqualTo(HttpStatus.OK);
    List<UUID> ids = poolIds(room, 2);

    var unset = put(room.commissioner(), url(room) + "/" + room.franchise(0), squad(ids));
    assertThat(unset.getStatusCode()).as(unset.getBody()).isEqualTo(HttpStatus.OK);
    JsonNode unsetPlayers = body(unset).get("franchises").get(0).get("players");
    assertThat(unsetPlayers.get(0).path("customCost").isNumber()).isFalse();
    assertThat(unsetPlayers.get(1).path("customCost").isNumber()).isFalse();

    for (long bad : List.of(-1L, PreviousSquadService.COST_MAX + 1)) {
      var refused =
          put(
              room.commissioner(),
              url(room) + "/" + room.franchise(0),
              Map.of(
                  "players",
                  List.of(Map.of("playerId", ids.get(0).toString(), "customCost", bad))));
      assertThat(refused.getStatusCode()).as(Long.toString(bad)).isEqualTo(HttpStatus.BAD_REQUEST);
    }

    var priced =
        put(
            room.commissioner(),
            url(room) + "/" + room.franchise(0),
            Map.of(
                "players",
                List.of(
                    Map.of("playerId", ids.get(0).toString(), "customCost", 700),
                    Map.of("playerId", ids.get(1).toString(), "customCost", 0))));
    assertThat(priced.getStatusCode()).as(priced.getBody()).isEqualTo(HttpStatus.OK);
    JsonNode players = body(priced).get("franchises").get(0).get("players");
    assertThat(body(priced).get("costMode").asText()).isEqualTo("custom");
    assertThat(players.get(0).get("customCost").asLong()).isEqualTo(700);
    assertThat(players.get(1).get("customCost").asLong()).isZero();
  }

  @Test
  void settingsAndSquadsAreLockedOnceTheAuctionIsScheduledAndEachEditBeforeIsLogged() {
    Room room = room(2, 8);
    List<UUID> ids = poolIds(room, 2);
    put(room.commissioner(), url(room) + "/" + room.franchise(0), squad(ids));

    ObjectNode config =
        (ObjectNode) body(get(room.commissioner(), "/api/rooms/" + room.id())).get("config");
    ((ObjectNode) config.get("retention")).put("maxRetentions", 3);
    int version = configVersion(room.commissioner(), room.id());
    var edited =
        put(
            room.commissioner(),
            "/api/rooms/" + room.id() + "/config",
            Map.of("version", version, "config", config));
    assertThat(edited.getStatusCode()).as(edited.getBody()).isEqualTo(HttpStatus.OK);
    assertThat(logCount(room, "retention_config_saved")).isEqualTo(1);

    clock.freeze(T0.minusSeconds(60));
    assertThat(schedule(room, T0).getStatusCode()).isEqualTo(HttpStatus.OK);

    ObjectNode later =
        (ObjectNode) body(get(room.commissioner(), "/api/rooms/" + room.id())).get("config");
    ((ObjectNode) later.get("retention")).put("maxRetentions", 1);
    var refused =
        put(
            room.commissioner(),
            "/api/rooms/" + room.id() + "/config",
            Map.of("version", configVersion(room.commissioner(), room.id()), "config", later));
    assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(body(refused).get("error").asText()).isEqualTo("room_locked");
    assertThat(logCount(room, "retention_config_saved")).isEqualTo(1);

    var squadRefused =
        put(
            room.commissioner(),
            url(room) + "/" + room.franchise(1),
            squad(poolIds(room, 4).subList(2, 4)));
    assertThat(squadRefused.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(logCount(room, "retention_squad_saved")).isEqualTo(1);
    assertThat(body(get(room.commissioner(), url(room))).get("editable").asBoolean()).isFalse();

    // A config save that leaves retention alone still works in the lobby.
    ObjectNode same =
        (ObjectNode) body(get(room.commissioner(), "/api/rooms/" + room.id())).get("config");
    same.put("rtmRaiseSeconds", 25);
    var ok =
        put(
            room.commissioner(),
            "/api/rooms/" + room.id() + "/config",
            Map.of("version", configVersion(room.commissioner(), room.id()), "config", same));
    assertThat(ok.getStatusCode()).as(ok.getBody()).isEqualTo(HttpStatus.OK);
  }

  @Test
  void theAdvanceEndpointNoLongerOpensRetention() {
    Room room = room(2, 8);

    var refused =
        post(
            room.commissioner(),
            "/api/rooms/" + room.id() + "/transitions",
            Map.of("to", "retention"));

    assertThat(refused.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(
            jdbc.queryForObject(
                "SELECT state FROM rooms WHERE id = ?", String.class, UUID.fromString(room.id())))
        .isEqualTo("setup");
  }
}
