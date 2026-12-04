package com.paddleup.scoring.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.fasterxml.jackson.databind.JsonNode;
import com.paddleup.auction.service.AuctionResultsPort;
import com.paddleup.scoring.ScoringIT;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** AC-7: the six season reads over real HTTP for a member, a non-member and a Commissioner. */
class LeaderboardApiIT extends ScoringIT {

  @MockitoBean AuctionResultsPort auctionResults;

  private UUID franchise;

  private String base() {
    return "/api/rooms/" + roomId + "/scoring";
  }

  private List<String> urls() {
    UUID p = player.poolPlayerId();
    return List.of(
        base() + "/standings",
        base() + "/results",
        base() + "/results/m1",
        base() + "/players",
        base() + "/players/" + p + "/matches",
        base() + "/results/m1/players/" + p);
  }

  @BeforeEach
  void scored() {
    franchise =
        jdbc.queryForObject(
            "SELECT id FROM franchises WHERE room_id = ? AND owner_user_id = ?",
            UUID.class,
            roomId,
            userId(manager));
    when(auctionResults.owners(roomId)).thenReturn(Map.of(player.poolPlayerId(), franchise));
    jdbc.update(
        "INSERT INTO scoring_points (room_id, match_id, pool_player_id, total, lines,"
            + " rule_set_version, computed_at) VALUES (?, 'm1', ?, 12.5,"
            + " '[{\"ruleId\":\"r\",\"label\":\"Rule\",\"points\":12.5}]'::jsonb, 1, now())",
        roomId,
        player.poolPlayerId());
    clock.freeze(START.plusSeconds(3600));
  }

  @Test
  void aMemberGets200OnEveryEndpoint() {
    for (String url : urls()) {
      ResponseEntity<String> r = get(manager, url);
      assertThat(r.getStatusCode()).as(url + " " + r.getBody()).isEqualTo(HttpStatus.OK);
    }
  }

  @Test
  void aNonMemberGets404OnEveryEndpointAndAnonymousGets401() {
    Person stranger = person();
    for (String url : urls()) {
      ResponseEntity<String> r = get(stranger, url);
      assertThat(r.getStatusCode()).as(url).isEqualTo(HttpStatus.NOT_FOUND);
      assertThat(body(r).get("error").asText()).isEqualTo("room_not_found");
      assertThat(get(null, url).getStatusCode()).as(url).isEqualTo(HttpStatus.UNAUTHORIZED);
    }
  }

  @Test
  void aCommissionerWithoutAFranchiseReadsAllOfThemWithNoCallerNumbers() {
    for (String url : urls()) {
      assertThat(get(commissioner, url).getStatusCode()).as(url).isEqualTo(HttpStatus.OK);
    }

    JsonNode results = body(get(commissioner, base() + "/results"));
    assertThat(results.get(0).get("myPoints").isNull()).isTrue();
    assertThat(results.get(0).get("myRank").isNull()).isTrue();
    assertThat(body(get(commissioner, base() + "/results/m1")).get("mine")).isEmpty();
    JsonNode standings = body(get(commissioner, base() + "/standings"));
    assertThat(standings.get("rows").get(0).get("mine").asBoolean()).isFalse();
  }

  @Test
  void theBodiesCarryTheNumbersTheScreensShow() {
    JsonNode standings = body(get(manager, base() + "/standings"));
    assertThat(standings.get("matchesScored").asInt()).isEqualTo(1);
    assertThat(standings.get("rows").get(0).get("franchiseId").asText())
        .isEqualTo(franchise.toString());
    assertThat(standings.get("rows").get(0).get("total").decimalValue())
        .isEqualByComparingTo("12.5");
    assertThat(standings.get("rows").get(0).get("movement").isNull()).isTrue();

    JsonNode breakdown =
        body(get(manager, base() + "/results/m1/players/" + player.poolPlayerId()));
    assertThat(breakdown.get("total").decimalValue()).isEqualByComparingTo("12.5");
    assertThat(breakdown.get("lines").get(0).get("label").asText()).isEqualTo("Rule");

    JsonNode results = body(get(manager, base() + "/results"));
    assertThat(results.get(0).get("myRank").asInt()).isEqualTo(1);
  }

  @Test
  void anUnknownMatchOrPlayerIs404WithItsCode() {
    UUID p = player.poolPlayerId();
    var match = get(manager, base() + "/results/zz");
    assertThat(match.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(body(match).get("error").asText()).isEqualTo("unknown_match");
    var unknownPlayer = get(manager, base() + "/players/" + UUID.randomUUID() + "/matches");
    assertThat(unknownPlayer.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(body(unknownPlayer).get("error").asText()).isEqualTo("unknown_player");
    assertThat(get(manager, base() + "/results/zz/players/" + p).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(get(manager, base() + "/results/m1/players/not-a-uuid").getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
  }
}
