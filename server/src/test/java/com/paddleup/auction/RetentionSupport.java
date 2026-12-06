package com.paddleup.auction;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Lot;
import com.paddleup.auction.repository.AuctionEventRepository;
import com.paddleup.auction.repository.AuctionLotRepository;
import com.paddleup.auction.service.AuctionReducer;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

/**
 * Helpers for retention and right-to-match integration tests: a Continue room whose pool players
 * carry the cricket pack's tags, previous squads, the retention picks and the RTM decisions.
 */
public abstract class RetentionSupport extends AbstractAuctionIT {

  @Autowired protected AuctionEventRepository logRepo;
  @Autowired protected AuctionLotRepository lotRepo;

  /** Seconds before {@link #T0} the retention closes. */
  protected static final long CLOSE_BEFORE = 60;

  /**
   * Room config for the retention scenarios: costs are custom (set per player), at most {@code max}
   * retentions, and at most {@code cappedLimit} players of the first pack tag.
   */
  protected void retentionConfig(Room room, int max, int cappedLimit, String costMode) {
    ObjectNode config =
        (ObjectNode) body(get(room.commissioner(), "/api/rooms/" + room.id())).get("config");
    ObjectNode retention = (ObjectNode) config.get("retention");
    retention.put("maxRetentions", max).put("costMode", costMode);
    retention.putObject("tagLimits").put("capped", cappedLimit);
    retention
        .putArray("slabs")
        .addObject()
        .put("tag", "capped")
        .putArray("prices")
        .add(50)
        .add(40)
        .add(30);
    var saved =
        put(
            room.commissioner(),
            "/api/rooms/" + room.id() + "/config",
            Map.of("version", configVersion(room.commissioner(), room.id()), "config", config));
    assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
  }

  /** A 3-franchise room: F0 and F1 hold previous squads, F2 is new. R 2, one "capped" slot. */
  protected Room continueRoom(int players) {
    Room room = room(3, players);
    retentionConfig(room, 2, 1, "custom");
    tag(room, 0, "capped");
    tag(room, 1, "capped");
    tag(room, 2, "uncapped");
    tag(room, 3, "capped");
    List<UUID> pool = pool(room);
    assertThat(previous(room, 0, pool.subList(0, 3), 40).getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(previous(room, 1, pool.subList(3, 5), 25).getStatusCode()).isEqualTo(HttpStatus.OK);
    return room;
  }

  /** The pool players in play order. */
  protected List<UUID> pool(Room room) {
    return jdbc.queryForList(
        "SELECT id FROM room_pool_players WHERE room_id = ? ORDER BY position",
        UUID.class,
        UUID.fromString(room.id()));
  }

  /** Tags the player at pool {@code position} with {@code tag}. */
  protected void tag(Room room, int position, String tag) {
    jdbc.update(
        "UPDATE room_pool_players SET tag_keys = ARRAY[?]::text[] WHERE room_id = ? AND position"
            + " = ?",
        tag,
        UUID.fromString(room.id()),
        position);
  }

  /** Sets a previous squad; {@code costs} pairs each player with its custom cost (or null). */
  protected ResponseEntity<String> previous(
      Room room, int franchise, List<UUID> players, long cost) {
    List<Map<String, Object>> list = new ArrayList<>();
    for (UUID p : players) {
      var m = new LinkedHashMap<String, Object>();
      m.put("playerId", p.toString());
      m.put("customCost", cost);
      list.add(m);
    }
    return put(
        room.commissioner(),
        "/api/rooms/" + room.id() + "/previous-squads/" + room.franchise(franchise),
        Map.of("players", list));
  }

  /** A reschedule that names only the start, as the lobby's Change time does. */
  protected ResponseEntity<String> reschedule(Room room, Instant startsAt) {
    return put(
        room.commissioner(), auction(room, "/schedule"), Map.of("startsAt", startsAt.toString()));
  }

  protected ResponseEntity<String> scheduleContinue(Room room, Instant start, Instant close) {
    return put(
        room.commissioner(),
        auction(room, "/schedule"),
        Map.of(
            "startsAt",
            start.toString(),
            "mode",
            "continue",
            "retentionCloseAt",
            close.toString()));
  }

  protected ResponseEntity<String> retain(Room room, Person who, List<UUID> players) {
    return retain(room, who, UUID.randomUUID(), players);
  }

  protected ResponseEntity<String> retain(Room room, Person who, UUID intent, List<UUID> players) {
    return put(
        who,
        auction(room, "/retention"),
        Map.of(
            "intentId",
            intent.toString(),
            "players",
            players.stream().map(UUID::toString).toList()));
  }

  protected ResponseEntity<String> rtm(Room room, Person who, int lot, String action, Long amount) {
    return rtm(room, who, UUID.randomUUID(), lot, action, amount);
  }

  protected ResponseEntity<String> rtm(
      Room room, Person who, UUID intent, int lot, String action, Long amount) {
    var body = new LinkedHashMap<String, Object>();
    body.put("intentId", intent.toString());
    body.put("lot", lot);
    body.put("action", action);
    if (amount != null) {
      body.put("amount", amount);
    }
    return post(who, auction(room, "/rtm"), body);
  }

  /** The state rebuilt straight from the stored log, the way boot recovery does. */
  protected AuctionState fromLog(Room room) {
    UUID id = UUID.fromString(room.id());
    Map<UUID, Lot> catalog = new LinkedHashMap<>();
    lotRepo.byRoom(id).forEach(l -> catalog.put(l.playerId(), l));
    return AuctionReducer.replay(AuctionState.initial(id, catalog), logRepo.all(id));
  }

  /** What a restart would restore equals what the server shows: step, standing, time, cards. */
  protected void assertRestartRestores(Room room) {
    JsonNode shown = state(room, room.commissioner());
    AuctionState log = fromLog(room);
    assertThat(shown.get("lastSeq").asLong()).isEqualTo(log.lastSeq());
    assertThat(shown.get("currentBid").asLong()).isEqualTo(log.currentBid());
    assertThat(shown.has("rtm")).isEqualTo(log.rtm() != null);
    if (log.rtm() != null) {
      assertThat(shown.get("rtm").get("step").asText()).isEqualTo(log.rtm().step());
      assertThat(shown.get("rtm").get("rtmFranchiseId").asText())
          .isEqualTo(log.rtm().rtmFranchise().toString());
      assertThat(shown.get("rtm").get("standing").asLong()).isEqualTo(log.currentBid());
    }
    assertThat(shown.has("deadline")).isEqualTo(log.deadline() != null);
    if (log.deadline() != null) {
      assertThat(shown.get("deadline").asText()).isEqualTo(log.deadline().toString());
    }
    if (log.rtmSetup() != null) {
      for (JsonNode c : shown.get("cards")) {
        assertThat(c.get("cards").asInt())
            .isEqualTo(log.rtmSetup().cardsOf(UUID.fromString(c.get("franchiseId").asText())));
      }
    }
    for (JsonNode standing : shown.get("standings")) {
      UUID franchise = UUID.fromString(standing.get("franchiseId").asText());
      assertThat(standing.get("purse").asLong()).isEqualTo(log.purses().get(franchise));
      assertThat(standing.get("squad")).hasSize(log.squads().get(franchise).size());
    }
  }
}
