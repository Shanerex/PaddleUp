package com.paddleup.auction.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.paddleup.auction.AbstractAuctionIT;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** AC-3: the lot the server sends carries the stats of the first format the player has. */
class AuctionLotStatsIT extends AbstractAuctionIT {

  private static final String ONLY_BATTING_IN_T20I =
      """
      {"t20i":{"played":9,"groups":{"batting":{"runs":"804","avg":"28.7"},"bowling":{}}},
       "t20":{"played":70,"groups":{"batting":{"runs":"1,100"}}}}""";

  private static final String BOTH_GROUPS_IN_IPL =
      """
      {"t20":{"played":70,"groups":{"batting":{"runs":"1,100"}}},
       "ipl":{"played":41,"groups":{"batting":{"hs":"21*","runs":"86"},"bowling":{"wkts":"52"}}}}""";

  /** Gives pool player {@code name} a source season player holding {@code career}. */
  private void giveCareer(Room room, String name, String career) {
    UUID dataset =
        jdbc.queryForObject(
            "SELECT id FROM season_datasets WHERE pack_id = 'cricket-t20'"
                + " ORDER BY version DESC LIMIT 1",
            UUID.class);
    UUID source = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO season_players (id, dataset_id, position, name, country, role_key, tag_keys,"
            + " base_price, set_name, career_stats)"
            + " VALUES (?, ?, 900, ?, 'Chile', 'BAT', '{}', 20, 'Marquee', ?::jsonb)",
        source,
        dataset,
        name,
        career);
    jdbc.update(
        "UPDATE room_pool_players SET source_player_id = ?, origin = 'source'"
            + " WHERE room_id = ? AND name = ?",
        source,
        UUID.fromString(room.id()),
        name);
  }

  private void giveSourceWithoutCareer(Room room, String name) {
    UUID dataset =
        jdbc.queryForObject(
            "SELECT id FROM season_datasets WHERE pack_id = 'cricket-t20'"
                + " ORDER BY version DESC LIMIT 1",
            UUID.class);
    UUID source = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO season_players (id, dataset_id, position, name, country, role_key, tag_keys,"
            + " base_price, set_name) VALUES (?, ?, 901, ?, 'Chile', 'BAT', '{}', 20, 'Marquee')",
        source,
        dataset,
        name);
    jdbc.update(
        "UPDATE room_pool_players SET source_player_id = ?, origin = 'source'"
            + " WHERE room_id = ? AND name = ?",
        source,
        UUID.fromString(room.id()),
        name);
  }

  private Room liveRoom() {
    Room room = room(2, 6);
    giveCareer(room, "Player 1", ONLY_BATTING_IN_T20I);
    giveSourceWithoutCareer(room, "Player 2");
    giveCareer(room, "Player 4", BOTH_GROUPS_IN_IPL);
    goLive(room);
    return room;
  }

  @Test
  void theLotCarriesTheFirstFormatInPackPriorityWithOnlyTheGroupsThatHaveValues() {
    Room room = liveRoom();

    JsonNode lot = state(room, room.manager(0)).get("lot");

    assertThat(lot.get("name").asText()).isEqualTo("Player 1");
    JsonNode stats = lot.get("stats");
    assertThat(stats.get("format").asText()).isEqualTo("t20i");
    assertThat(stats.get("played").asInt()).isEqualTo(9);
    assertThat(stats.get("groups")).hasSize(1);
    assertThat(stats.get("groups").get(0).get("id").asText()).isEqualTo("batting");
    assertThat(stats.get("groups").get(0).get("values").findValuesAsText("id"))
        .containsExactly("runs", "avg");
    assertThat(stats.get("groups").get(0).get("values").findValuesAsText("value"))
        .containsExactly("804", "28.7");
  }

  @Test
  void aPlayerWithoutStatsOrAddedByHandHasNoStatsOnTheLot() {
    Room room = liveRoom();

    bid(room, room.manager(0), 1, 20);
    advance(10);
    tick();
    JsonNode next = state(room, room.manager(0)).get("nextLot");

    assertThat(next.get("name").asText()).isEqualTo("Player 2");
    assertThat(next.path("stats").isNull() || next.path("stats").isMissingNode()).isTrue();
    assertThat(
            jdbc.queryForObject(
                "SELECT career_stats IS NULL FROM auction_lots WHERE room_id = ? AND name = 'Player 3'",
                Boolean.class,
                UUID.fromString(room.id())))
        .isTrue();
  }

  @Test
  void theChoiceIsFrozenWithTheCardAndSurvivesReload() {
    Room room = liveRoom();

    String frozen =
        jdbc.queryForObject(
            "SELECT career_stats::text FROM auction_lots WHERE room_id = ? AND name = 'Player 4'",
            String.class,
            UUID.fromString(room.id()));

    assertThat(frozen).contains("\"format\": \"ipl\"").contains("\"played\": 41");
    assertThat(frozen).contains("\"bowling\"").contains("\"wkts\"");
  }

  @Test
  void theLotOpenedEventCarriesTheCardWithItsStats() {
    Room room = liveRoom();

    JsonNode opened = null;
    for (JsonNode e : events(room, room.manager(0), 0).get("events")) {
      if (e.get("kind").asText().equals("lot_opened")) {
        opened = e;
        break;
      }
    }

    assertThat(opened).isNotNull();
    assertThat(opened.get("payload").get("card").get("stats").get("format").asText())
        .isEqualTo("t20i");
  }

  @Test
  void anEditedPlayerKeepsItsSourceStatsOnlyWhileItKeepsTheSourceName() {
    Room room = room(2, 6);
    giveCareer(room, "Player 1", ONLY_BATTING_IN_T20I);
    giveCareer(room, "Player 2", BOTH_GROUPS_IN_IPL);
    UUID id = UUID.fromString(room.id());
    jdbc.update(
        "UPDATE room_pool_players SET origin = 'edited', base_price = 40"
            + " WHERE room_id = ? AND name = 'Player 1'",
        id);
    jdbc.update(
        "UPDATE room_pool_players SET origin = 'edited', name = 'Someone Else'"
            + " WHERE room_id = ? AND name = 'Player 2'",
        id);
    goLive(room);

    String sql = "SELECT career_stats IS NULL FROM auction_lots WHERE room_id = ? AND name = ?";
    assertThat(jdbc.queryForObject(sql, Boolean.class, id, "Player 1")).isFalse();
    assertThat(jdbc.queryForObject(sql, Boolean.class, id, "Someone Else")).isTrue();
  }

  @Test
  void theRoomsPackLabelsCarryTheCareerStatsVocabularyForTheClient() {
    Room room = liveRoom();

    JsonNode block =
        body(get(room.manager(0), "/api/rooms/" + room.id())).get("packLabels").get("careerStats");

    assertThat(block.get("formats").findValuesAsText("id")).containsExactly("ipl", "t20i", "t20");
    assertThat(block.get("groups").findValuesAsText("label")).contains("Batting", "Bowling");
    assertThat(block.get("emptyState").asText()).isEqualTo("No stats available for player");
    assertThat(block.get("heading").asText()).isEqualTo("{format} career");
    assertThat(block.get("played").get("id").asText()).isEqualTo("matches");
    assertThat(block.get("played").get("one").asText()).isEqualTo("{n} match");
  }
}
