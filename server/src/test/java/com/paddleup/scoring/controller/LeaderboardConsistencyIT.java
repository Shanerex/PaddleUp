package com.paddleup.scoring.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

import com.paddleup.auction.service.AuctionResultsPort;
import com.paddleup.scoring.ScoringIT;
import com.paddleup.scoring.dto.ClearFieldsRequest;
import com.paddleup.scoring.dto.FieldRefDto;
import com.paddleup.scoring.dto.FieldValueDto;
import com.paddleup.scoring.dto.SaveSheetRequest;
import com.paddleup.scoring.service.ManualStatsService;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * AC-6, AC-15: reads are idempotent over recomputes, follow every manual write on the next read,
 * and the tab count flips on the first scored match whatever state the room is in.
 */
class LeaderboardConsistencyIT extends ScoringIT {

  @MockitoBean AuctionResultsPort auctionResults;
  @Autowired ManualStatsService manual;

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

  private List<String> bodies() {
    List<String> out = new ArrayList<>();
    for (String url : urls()) {
      var r = get(manager, url);
      assertThat(r.getStatusCode().is2xxSuccessful()).as(url + r.getBody()).isTrue();
      out.add(r.getBody());
    }
    return out;
  }

  @BeforeEach
  void owned() {
    franchise =
        jdbc.queryForObject(
            "SELECT id FROM franchises WHERE room_id = ? AND owner_user_id = ?",
            UUID.class,
            roomId,
            userId(manager));
    when(auctionResults.owners(roomId)).thenReturn(Map.of(player.poolPlayerId(), franchise));
    clock.freeze(START.plusSeconds(3600));
  }

  private void save(String runs) {
    manual.save(
        roomId,
        user(commissioner),
        "m1",
        player.poolPlayerId(),
        new SaveSheetRequest(List.of(new FieldValueDto("runs", null, new BigDecimal(runs)))));
  }

  @Test
  void recomputingTwiceOrTheWholeRoomLeavesEveryResponseByteIdentical() {
    provider(datasetId, "m1", player.sourcePlayerId(), "40");
    scoring.recompute(roomId, "m1");
    List<String> first = bodies();

    scoring.recompute(roomId, "m1");
    assertThat(bodies()).isEqualTo(first);
    scoring.recomputeRoom(roomId);
    assertThat(bodies()).isEqualTo(first);
    assertThat(first.get(0)).contains("\"matchesScored\":1");
  }

  @Test
  void aManualSaveThenAClearChangesTheStandingsOnTheNextRead() {
    String empty = get(manager, base() + "/standings").getBody();
    assertThat(body(get(manager, base() + "/standings")).get("matchesScored").asInt()).isZero();

    save("52");
    var saved = body(get(manager, base() + "/standings"));
    assertThat(saved.get("matchesScored").asInt()).isEqualTo(1);
    assertThat(saved.get("rows").get(0).get("total").decimalValue()).isPositive();
    assertThat(get(manager, base() + "/standings").getBody()).isNotEqualTo(empty);

    manual.clear(
        roomId,
        user(commissioner),
        "m1",
        player.poolPlayerId(),
        new ClearFieldsRequest(List.of(new FieldRefDto("runs", null))));
    assertThat(get(manager, base() + "/standings").getBody()).isEqualTo(empty);
    assertThat(body(get(manager, base() + "/results"))).isEmpty();
  }

  @Test
  void theFirstScoredMatchFlipsTheCountInACompletedRoomToo() {
    jdbc.update("UPDATE rooms SET state = 'completed' WHERE id = ?", roomId);
    assertThat(body(get(manager, base() + "/standings")).get("matchesScored").asInt()).isZero();
    assertThat(body(get(manager, base() + "/standings")).get("rows").get(0).get("rank").asInt())
        .isEqualTo(1);

    jdbc.update(
        "INSERT INTO scoring_points (room_id, match_id, pool_player_id, total, lines,"
            + " rule_set_version, computed_at) VALUES (?, 'm1', ?, 5, '[]'::jsonb, 1, now())",
        roomId,
        player.poolPlayerId());

    assertThat(body(get(manager, base() + "/standings")).get("matchesScored").asInt()).isEqualTo(1);
  }
}
