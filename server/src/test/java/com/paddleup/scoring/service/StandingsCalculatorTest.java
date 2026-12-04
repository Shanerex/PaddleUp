package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.scoring.service.StandingsCalculator.Row;
import com.paddleup.scoring.service.StandingsCalculator.Team;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** AC-1, AC-4, AC-5: totals, shared ranks, last, trend, movement and per-match rank. */
class StandingsCalculatorTest {

  static final Team ASH = new Team(UUID.randomUUID(), "Ash");
  static final Team BEN = new Team(UUID.randomUUID(), "Ben");
  static final Team CAL = new Team(UUID.randomUUID(), "Cal");
  static final Team DEV = new Team(UUID.randomUUID(), "Dev");
  static final List<Team> TEAMS = List.of(DEV, CAL, BEN, ASH);

  /** One match: the given points in team order ASH, BEN, CAL, DEV (missing = scored nothing). */
  static Map<UUID, BigDecimal> match(String... points) {
    Team[] order = {ASH, BEN, CAL, DEV};
    Map<UUID, BigDecimal> m = new LinkedHashMap<>();
    for (int i = 0; i < points.length; i++) {
      if (points[i] != null) {
        m.put(order[i].id(), new BigDecimal(points[i]));
      }
    }
    return m;
  }

  static Row row(List<Row> rows, Team team) {
    return rows.stream().filter(r -> r.id().equals(team.id())).findFirst().orElseThrow();
  }

  @Test
  void totalsAreTheSumOfEveryMatchAndRowsListBestFirst() {
    var rows =
        StandingsCalculator.standings(
            TEAMS, List.of(match("10", "20", "5", "0"), match("1.5", "2", "30", null)));

    assertThat(rows).extracting(Row::id).containsExactly(CAL.id(), BEN.id(), ASH.id(), DEV.id());
    assertThat(row(rows, ASH).total()).isEqualByComparingTo("11.5");
    assertThat(row(rows, BEN).total()).isEqualByComparingTo("22");
    assertThat(row(rows, CAL).total()).isEqualByComparingTo("35");
    assertThat(row(rows, DEV).total()).isEqualByComparingTo("0");
    assertThat(rows).extracting(Row::rank).containsExactly(1, 2, 3, 4);
  }

  @Test
  void equalTotalsShareARankTheNextRankSkipsAndTheyListByName() {
    var rows =
        StandingsCalculator.standings(TEAMS, List.of(match("10", "10", "7", "7"), match("0", "0")));

    assertThat(rows).extracting(Row::id).containsExactly(ASH.id(), BEN.id(), CAL.id(), DEV.id());
    assertThat(rows).extracting(Row::rank).containsExactly(1, 1, 3, 3);
  }

  @Test
  void aTieOnThreeSharesRankOneAndSkipsToFour() {
    var rows = StandingsCalculator.standings(TEAMS, List.of(match("5", "5", "5", "1")));

    assertThat(rows).extracting(Row::rank).containsExactly(1, 1, 1, 4);
  }

  @Test
  void equalTotalsOfDifferentScaleStillTie() {
    var rows = StandingsCalculator.standings(TEAMS, List.of(match("10.0", "10.00", "3", "2")));

    assertThat(rows).extracting(Row::rank).containsExactly(1, 1, 3, 4);
  }

  @Test
  void noScoredMatchGivesEveryFranchiseZeroAtRankOneByNameWithNoTrendOrMovement() {
    var rows = StandingsCalculator.standings(TEAMS, List.of());

    assertThat(rows).extracting(Row::id).containsExactly(ASH.id(), BEN.id(), CAL.id(), DEV.id());
    assertThat(rows).allSatisfy(r -> assertThat(r.rank()).isEqualTo(1));
    assertThat(rows).allSatisfy(r -> assertThat(r.total()).isEqualByComparingTo("0"));
    assertThat(rows).allSatisfy(r -> assertThat(r.last()).isEqualByComparingTo("0"));
    assertThat(rows).allSatisfy(r -> assertThat(r.trend()).isEmpty());
    assertThat(rows).allSatisfy(r -> assertThat(r.movement()).isNull());
  }

  @Test
  void lastIsTheLatestMatchAndTheTrendHoldsAtMostSixOldestFirst() {
    List<Map<UUID, BigDecimal>> matches = new ArrayList<>();
    for (int i = 1; i <= 8; i++) {
      matches.add(match(String.valueOf(i), "0", "0", "0"));
    }

    var ash = row(StandingsCalculator.standings(TEAMS, matches), ASH);

    assertThat(ash.last()).isEqualByComparingTo("8");
    assertThat(ash.trend()).hasSize(6);
    assertThat(ash.trend().stream().map(BigDecimal::intValue)).containsExactly(3, 4, 5, 6, 7, 8);
    assertThat(ash.total()).isEqualByComparingTo("36");
  }

  @Test
  void aFranchiseThatMissedAMatchCountsZeroInItsTrend() {
    var rows = StandingsCalculator.standings(TEAMS, List.of(match("4", "9"), match(null, "1")));

    assertThat(row(rows, ASH).trend().stream().map(BigDecimal::intValue)).containsExactly(4, 0);
    assertThat(row(rows, ASH).last()).isEqualByComparingTo("0");
  }

  @Test
  void movementIsNullAfterOneMatch() {
    var rows = StandingsCalculator.standings(TEAMS, List.of(match("3", "2", "1", "0")));

    assertThat(rows).allSatisfy(r -> assertThat(r.movement()).isNull());
  }

  @Test
  void movementAfterTwoMatchesIsTheRankBeforeMinusTheRankNow() {
    // after match 1: ASH 3 (1), BEN 2 (2), CAL 1 (3), DEV 0 (4)
    // after match 2: CAL 11 (1), ASH 3 (2), BEN 2 (3), DEV 0 (4)
    var rows =
        StandingsCalculator.standings(
            TEAMS, List.of(match("3", "2", "1", "0"), match("0", "0", "10", "0")));

    assertThat(row(rows, CAL).movement()).isEqualTo(2);
    assertThat(row(rows, ASH).movement()).isEqualTo(-1);
    assertThat(row(rows, BEN).movement()).isEqualTo(-1);
    assertThat(row(rows, DEV).movement()).isZero();
  }

  @Test
  void movementUsesOnlyTheLatestMatchNotTheEarlierOnes() {
    var rows =
        StandingsCalculator.standings(
            TEAMS, List.of(match("0", "9"), match("20", "0"), match("0", "5", "40")));

    // before the last match: ASH 20 (1), BEN 9 (2), CAL 0 (3 shared with DEV); now CAL 40 (1)
    assertThat(row(rows, CAL).movement()).isEqualTo(2);
    assertThat(row(rows, ASH).movement()).isEqualTo(-1);
    assertThat(row(rows, BEN).movement()).isEqualTo(-1);
    assertThat(row(rows, DEV).movement()).isEqualTo(-1);
  }

  @Test
  void rankInOneMatchSharesTiesAndRanksUnscoredFranchisesLast() {
    var ranks = StandingsCalculator.rankIn(TEAMS, match("8", "8", "2"));

    assertThat(ranks.get(ASH.id())).isEqualTo(1);
    assertThat(ranks.get(BEN.id())).isEqualTo(1);
    assertThat(ranks.get(CAL.id())).isEqualTo(3);
    assertThat(ranks.get(DEV.id())).isEqualTo(4);
  }
}
