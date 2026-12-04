package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.scoring.dto.ProviderStatLineDto;
import com.paddleup.scoring.dto.ScoredMatchDto;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** AC-8: the scored matches newest first with the caller's points and rank. */
class LeaderboardMatchesIT extends LeaderboardIT {

  @Test
  void onlyScoredMatchesListNewestFirstWithTheirNumberLabelAndChip() {
    matches.upsertMatch(datasetId, "m2", START.plus(Duration.ofDays(1)), "Eliminator");
    points("m1", pool.get(0), "3");
    points("m3", pool.get(0), "4");

    List<ScoredMatchDto> list = leaderboard.matches(roomId, user(manager));

    assertThat(list).extracting(m -> m.match().matchId()).containsExactly("m3", "m1");
    assertThat(list).extracting(m -> m.match().n()).containsExactly(3, 1);
    assertThat(list.get(1).match().startsAt()).isEqualTo(START);
    assertThat(list.get(0).match().chip()).isEqualTo("NO_DATA");
  }

  @Test
  void theChipFollowsTheSourceOfTheMatchAsInStatEntry() {
    matches.putProviderStats(
        datasetId,
        "m1",
        List.of(
            new ProviderStatLineDto(
                pool.get(0).sourcePlayerId(),
                Map.of("runs", new BigDecimal("5"), "in-playing-xi", BigDecimal.ONE),
                null)));
    points("m1", pool.get(0), "3");
    points("m2", pool.get(1), "3");
    jdbc.update(
        "INSERT INTO scoring_stat_overrides (room_id, match_id, pool_player_id, stat, event_type,"
            + " value) VALUES (?, 'm2', ?, 'runs', '', 7)",
        roomId,
        pool.get(1).poolPlayerId());

    List<ScoredMatchDto> list = leaderboard.matches(roomId, user(manager));

    assertThat(list).extracting(m -> m.match().chip()).containsExactly("MANUAL", "PROVIDER");
  }

  @Test
  void aMatchAfterTheServerClockIsUpcoming() {
    points("m3", pool.get(0), "3");
    clock.freeze(START.plus(Duration.ofDays(1)));

    assertThat(leaderboard.matches(roomId, user(manager)).get(0).match().chip())
        .isEqualTo("UPCOMING");
  }

  @Test
  void theCallersFranchisePointsAndItsRankInEachMatch() {
    own(franchise1, pool.get(0));
    own(franchise2, pool.get(1));
    points("m1", pool.get(0), "9");
    points("m1", pool.get(1), "4");
    points("m2", pool.get(0), "1");
    points("m2", pool.get(1), "4");
    points("m3", pool.get(2), "50");

    List<ScoredMatchDto> list = leaderboard.matches(roomId, user(manager));

    assertThat(list)
        .extracting(ScoredMatchDto::myPoints)
        .usingComparatorForType(BigDecimal::compareTo, BigDecimal.class)
        .containsExactly(BigDecimal.ZERO, new BigDecimal("1"), new BigDecimal("9"));
    // m3 nobody owns the scorer: both franchises on 0 share rank 1.
    assertThat(list).extracting(ScoredMatchDto::myRank).containsExactly(1, 2, 1);
  }

  @Test
  void aCallerWithoutAFranchiseGetsNullPointsAndRank() {
    own(franchise1, pool.get(0));
    points("m1", pool.get(0), "9");

    ScoredMatchDto only = leaderboard.matches(roomId, user(commissioner)).get(0);

    assertThat(only.myPoints()).isNull();
    assertThat(only.myRank()).isNull();
  }

  @Test
  void noStoredPointsGivesAnEmptyList() {
    assertThat(leaderboard.matches(roomId, user(manager))).isEmpty();
  }
}
