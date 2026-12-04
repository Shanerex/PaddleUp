package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

import com.paddleup.scoring.dto.FieldValueDto;
import com.paddleup.scoring.dto.SaveSheetRequest;
import com.paddleup.scoring.dto.StandingRowDto;
import com.paddleup.scoring.dto.StandingsDto;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/** AC-1, AC-2, AC-3, AC-15: standings built at read time from stored rows and auction owners. */
@TestPropertySource(properties = "paddleup.ingestion.enabled=false")
class LeaderboardStandingsIT extends LeaderboardIT {

  @MockitoBean IngestionService ingestion;
  @Autowired ManualStatsService manual;

  private StandingRowDto row(StandingsDto standings, java.util.UUID franchise) {
    return standings.rows().stream()
        .filter(r -> r.franchiseId().equals(franchise))
        .findFirst()
        .orElseThrow();
  }

  @Test
  void aFranchiseTotalIsTheSumOfItsOwnedPlayersRowsAndAnUnownedPlayerAddsNothing() {
    own(franchise1, pool.get(0), pool.get(1));
    own(franchise2, pool.get(2));
    points("m1", pool.get(0), "10");
    points("m1", pool.get(1), "2.5");
    points("m1", pool.get(2), "4");
    points("m1", pool.get(3), "99");
    points("m2", pool.get(0), "1");

    StandingsDto standings = leaderboard.standings(roomId, user(manager));

    assertThat(standings.matchesScored()).isEqualTo(2);
    assertThat(standings.rows()).hasSize(2);
    assertThat(row(standings, franchise1).total()).isEqualByComparingTo("13.5");
    assertThat(row(standings, franchise1).rank()).isEqualTo(1);
    assertThat(row(standings, franchise1).last()).isEqualByComparingTo("1");
    assertThat(row(standings, franchise2).total()).isEqualByComparingTo("4");
    assertThat(row(standings, franchise2).rank()).isEqualTo(2);
    assertThat(row(standings, franchise2).last()).isEqualByComparingTo("0");
    assertThat(row(standings, franchise1).trend())
        .extracting(BigDecimal::intValue)
        .containsExactly(12, 1);
    assertThat(row(standings, franchise1).movement()).isZero();
    assertThat(row(standings, franchise1).mine()).isTrue();
    assertThat(row(standings, franchise2).mine()).isFalse();
  }

  @Test
  void aCommissionerWithoutAFranchiseSeesTheSameRowsWithNoneMarkedMine() {
    own(franchise1, pool.get(0));
    points("m1", pool.get(0), "5");

    StandingsDto standings = leaderboard.standings(roomId, user(commissioner));

    assertThat(standings.rows()).hasSize(2);
    assertThat(standings.rows()).noneMatch(StandingRowDto::mine);
    assertThat(row(standings, franchise1).total()).isEqualByComparingTo("5");
  }

  @Test
  void withNoStoredPointsEveryFranchiseIsZeroAtRankOneWithNoTrendOrMovement() {
    StandingsDto standings = leaderboard.standings(roomId, user(manager));

    assertThat(standings.matchesScored()).isZero();
    assertThat(standings.rows()).hasSize(2);
    assertThat(standings.rows())
        .allSatisfy(
            r -> {
              assertThat(r.rank()).isEqualTo(1);
              assertThat(r.total()).isEqualByComparingTo("0");
              assertThat(r.last()).isEqualByComparingTo("0");
              assertThat(r.trend()).isEmpty();
              assertThat(r.movement()).isNull();
            });
    assertThat(standings.rows())
        .extracting(StandingRowDto::name)
        .isSortedAccordingTo(String.CASE_INSENSITIVE_ORDER);
  }

  @Test
  void aTieSharesTheRankAndMovementShowsTheChangeAfterTheSecondMatch() {
    own(franchise1, pool.get(0));
    own(franchise2, pool.get(1));
    points("m1", pool.get(0), "6");
    points("m1", pool.get(1), "3");
    var afterOne = leaderboard.standings(roomId, user(manager));
    assertThat(afterOne.rows()).allSatisfy(r -> assertThat(r.movement()).isNull());

    points("m2", pool.get(1), "3");
    var afterTwo = leaderboard.standings(roomId, user(manager));

    assertThat(afterTwo.rows()).extracting(StandingRowDto::rank).containsExactly(1, 1);
    assertThat(row(afterTwo, franchise1).movement()).isZero();
    assertThat(row(afterTwo, franchise2).movement()).isEqualTo(1);
  }

  @Test
  void manualOnlyPointsGiveNonZeroStandingsWithIngestionOffAndNoProviderIsCalled() {
    own(franchise1, pool.get(0));
    int callsBefore = jdbc.queryForObject("SELECT count(*) FROM ingest_calls", Integer.class);
    int runsBefore = jdbc.queryForObject("SELECT count(*) FROM ingest_runs", Integer.class);
    clock.freeze(START.plusSeconds(60));
    manual.save(
        roomId,
        user(commissioner),
        "m1",
        pool.get(0).poolPlayerId(),
        new SaveSheetRequest(List.of(new FieldValueDto("runs", null, new BigDecimal("40")))));

    StandingsDto standings = leaderboard.standings(roomId, user(manager));

    assertThat(standings.matchesScored()).isEqualTo(1);
    assertThat(row(standings, franchise1).total()).isPositive();
    assertThat(row(standings, franchise1).rank()).isEqualTo(1);
    verifyNoInteractions(ingestion);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM ingest_calls", Integer.class))
        .isEqualTo(callsBefore);
    assertThat(jdbc.queryForObject("SELECT count(*) FROM ingest_runs", Integer.class))
        .isEqualTo(runsBefore);
  }
}
