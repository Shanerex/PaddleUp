package com.paddleup.scoring.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.paddleup.auction.service.AuctionResultsPort;
import com.paddleup.rooms.AbstractRoomsIT;
import com.paddleup.rooms.service.ScoringRoomPort;
import com.paddleup.scoring.service.MatchStatsService;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.util.LinkedMultiValueMap;

/**
 * AC-16: the season views on the stub football pack with zero core changes: standings, matches, a
 * match, a player's matches and a breakdown all follow the pack's own roles, stats and rules.
 */
@TestPropertySource(
    properties = {
      "paddleup.packs.dir=src/test/resources/packs/stub",
      "paddleup.admin.emails=lb-stub-admin@example.test"
    })
class LeaderboardStubPackIT extends AbstractRoomsIT {

  private static final String CSV =
      """
      name,country,role,tags,base_price,set,provider_id
      Ana Gil,Spain,gk,local,500000,Keepers,
      Bo Dan,Brazil,def,foreign,1000000,Defence,
      Di Fox,Chile,fwd,foreign,300000,Attack,
      """;

  @MockitoBean AuctionResultsPort auctionResults;
  @Autowired MatchStatsService matches;
  @Autowired ScoringRoomPort port;

  private void importStubSeason() {
    var parts = new LinkedMultiValueMap<String, Object>();
    parts.add("packId", "stub-football");
    parts.add(
        "file",
        new ByteArrayResource(CSV.getBytes(StandardCharsets.UTF_8)) {
          @Override
          public String getFilename() {
            return "football.csv";
          }
        });
    var headers = new HttpHeaders();
    headers.setContentType(MediaType.MULTIPART_FORM_DATA);
    headers.add(HttpHeaders.COOKIE, signIn("lb-stub-admin@example.test"));
    var imported =
        rest.exchange(
            "/api/admin/datasets", HttpMethod.POST, new HttpEntity<>(parts, headers), String.class);
    assertThat(imported.getStatusCode()).as(imported.getBody()).isEqualTo(HttpStatus.CREATED);
  }

  @Test
  void everySeasonViewReadsThePacksOwnRolesStatsAndRules() {
    importStubSeason();
    Person commissioner = person();
    UUID roomId = UUID.fromString(createRoom(commissioner, "stub-football", "standard"));
    Person manager = insertManager(roomId.toString(), "sky");
    UUID franchise =
        jdbc.queryForObject(
            "SELECT id FROM franchises WHERE room_id = ? AND owner_user_id = ?",
            UUID.class,
            roomId,
            userId(manager));
    var keeper = port.players(roomId).get(0);
    when(auctionResults.owners(roomId)).thenReturn(Map.of(keeper.poolPlayerId(), franchise));
    UUID dataset = port.ruleInputs(roomId).datasetId();
    Instant start = Instant.parse("2027-04-01T14:00:00Z");
    matches.upsertMatch(dataset, "s1", start, "Opener");
    clock.freeze(start.plusSeconds(60));
    String stats =
        "/api/rooms/" + roomId + "/stat-entry/matches/s1/players/" + keeper.poolPlayerId();
    var saved =
        put(
            commissioner,
            stats,
            Map.of(
                "fields",
                List.of(
                    Map.of("stat", "goals", "eventType", "penalty", "value", 2),
                    Map.of("stat", "assists", "value", 3))));
    assertThat(saved.getStatusCode()).as(saved.getBody()).isEqualTo(HttpStatus.OK);
    var total = body(saved).get("after").decimalValue();
    String base = "/api/rooms/" + roomId + "/scoring";

    JsonNode standings = body(get(manager, base + "/standings"));
    assertThat(standings.get("matchesScored").asInt()).isEqualTo(1);
    assertThat(standings.get("rows").get(0).get("franchiseId").asText())
        .isEqualTo(franchise.toString());
    assertThat(standings.get("rows").get(0).get("total").decimalValue())
        .isEqualByComparingTo(total);

    JsonNode results = body(get(manager, base + "/results"));
    assertThat(results.get(0).get("match").get("label").asText()).isEqualTo("Opener");
    assertThat(results.get(0).get("match").get("chip").asText()).isEqualTo("MANUAL");
    assertThat(results.get(0).get("myPoints").decimalValue()).isEqualByComparingTo(total);

    JsonNode match = body(get(manager, base + "/results/s1"));
    assertThat(match.get("mine").get(0).get("role").asText()).isEqualTo("gk");
    assertThat(match.get("franchises").get(0).get("scorers").asInt()).isEqualTo(1);

    JsonNode player = body(get(manager, base + "/players/" + keeper.poolPlayerId() + "/matches"));
    assertThat(player.get("seasonTotal").decimalValue()).isEqualByComparingTo(total);
    assertThat(body(get(manager, base + "/players")).get(0).get("total").decimalValue())
        .isEqualByComparingTo(total);

    JsonNode breakdown = body(get(manager, base + "/results/s1/players/" + keeper.poolPlayerId()));
    assertThat(breakdown.get("total").decimalValue()).isEqualByComparingTo(total);
    assertThat(breakdown.get("lines").findValuesAsText("label")).isNotEmpty().doesNotContainNull();
    assertThat(breakdown.get("chip").asText()).isEqualTo("MANUAL");
  }
}
