package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paddleup.scoring.dto.PlayerMatchRowDto;
import com.paddleup.scoring.dto.PlayerMatchesDto;
import com.paddleup.scoring.dto.PlayerSeasonDto;
import com.paddleup.scoring.dto.ProviderStatLineDto;
import com.paddleup.scoring.exception.MatchRefusedException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** AC-14: season points per player and a player's scored matches, newest first. */
class LeaderboardPlayersIT extends LeaderboardIT {

  @Test
  void seasonPointsSumEachPlayersRowsAndCountTheirMatches() {
    points("m1", pool.get(0), "3");
    points("m2", pool.get(0), "4.5");
    points("m3", pool.get(1), "1");

    List<PlayerSeasonDto> season = leaderboard.seasonPoints(roomId, user(manager));

    assertThat(season).hasSize(2);
    PlayerSeasonDto first =
        season.stream()
            .filter(p -> p.poolPlayerId().equals(pool.get(0).poolPlayerId()))
            .findFirst()
            .orElseThrow();
    assertThat(first.total()).isEqualByComparingTo("7.5");
    assertThat(first.matches()).isEqualTo(2);
    assertThat(season.get(0).poolPlayerId()).isEqualTo(pool.get(0).poolPlayerId());
    assertThat(leaderboard.seasonPoints(roomId, user(commissioner))).hasSize(2);
  }

  @Test
  void noStoredPointsGiveNoSeasonRows() {
    assertThat(leaderboard.seasonPoints(roomId, user(manager))).isEmpty();
  }

  @Test
  void aPlayersMatchesListNewestFirstAndTheirPointsSumToTheSeasonTotal() {
    own(franchise1, pool.get(0));
    points("m1", pool.get(0), "3");
    points("m3", pool.get(0), "4.5");
    points("m2", pool.get(1), "99");

    PlayerMatchesDto view =
        leaderboard.playerMatches(roomId, user(manager), pool.get(0).poolPlayerId());

    assertThat(view.player().name()).isEqualTo(pool.get(0).name());
    assertThat(view.player().role()).isEqualTo(pool.get(0).role());
    assertThat(view.owner().id()).isEqualTo(franchise1);
    assertThat(view.rows()).extracting(r -> r.match().matchId()).containsExactly("m3", "m1");
    assertThat(view.rows()).extracting(r -> r.match().n()).containsExactly(3, 1);
    assertThat(view.seasonTotal()).isEqualByComparingTo("7.5");
    BigDecimal sum =
        view.rows().stream()
            .map(PlayerMatchRowDto::points)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    assertThat(sum).isEqualByComparingTo(view.seasonTotal());
    PlayerSeasonDto squad =
        leaderboard.seasonPoints(roomId, user(manager)).stream()
            .filter(p -> p.poolPlayerId().equals(pool.get(0).poolPlayerId()))
            .findFirst()
            .orElseThrow();
    assertThat(squad.total()).isEqualByComparingTo(view.seasonTotal());
  }

  @Test
  void eachRowCarriesTheSourceChipOfThePlayerInThatMatch() {
    matches.putProviderStats(
        datasetId,
        "m1",
        List.of(
            new ProviderStatLineDto(
                pool.get(0).sourcePlayerId(),
                Map.of("runs", new BigDecimal("5"), "in-playing-xi", BigDecimal.ONE),
                null)));
    jdbc.update(
        "INSERT INTO scoring_stat_overrides (room_id, match_id, pool_player_id, stat, event_type,"
            + " value) VALUES (?, ?, ?, 'runs', '', 7)",
        roomId,
        "m2",
        pool.get(0).poolPlayerId());
    jdbc.update(
        "INSERT INTO scoring_stat_overrides (room_id, match_id, pool_player_id, stat, event_type,"
            + " value) VALUES (?, ?, ?, 'runs', '', 7)",
        roomId,
        "m1",
        pool.get(0).poolPlayerId());
    points("m1", pool.get(0), "3");
    points("m2", pool.get(0), "3");

    PlayerMatchesDto view =
        leaderboard.playerMatches(roomId, user(manager), pool.get(0).poolPlayerId());

    assertThat(view.rows())
        .extracting(PlayerMatchRowDto::chip)
        .containsExactly("MANUAL", "PROVIDER_MANUAL");
  }

  @Test
  void aPlayerWithNoRowsHasAnEmptyListAndAZeroTotalAndAnUnownedPlayerHasNoOwner() {
    PlayerMatchesDto view =
        leaderboard.playerMatches(roomId, user(manager), pool.get(3).poolPlayerId());

    assertThat(view.rows()).isEmpty();
    assertThat(view.seasonTotal()).isEqualByComparingTo("0");
    assertThat(view.owner()).isNull();
  }

  @Test
  void anUnknownPlayerIs404() {
    assertThatThrownBy(() -> leaderboard.playerMatches(roomId, user(manager), UUID.randomUUID()))
        .isInstanceOf(MatchRefusedException.class)
        .extracting(e -> ((MatchRefusedException) e).code())
        .isEqualTo("unknown_player");
  }
}
