package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paddleup.scoring.dto.BreakdownDto;
import com.paddleup.scoring.dto.FieldValueDto;
import com.paddleup.scoring.dto.PointsLineDto;
import com.paddleup.scoring.dto.SaveSheetRequest;
import com.paddleup.scoring.exception.MatchRefusedException;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** AC-10: one player in one match, line by line. */
class LeaderboardBreakdownIT extends LeaderboardIT {

  @Autowired ManualStatsService manual;

  private void save(String match, UUID player, String stat, String value) {
    manual.save(
        roomId,
        user(commissioner),
        match,
        player,
        new SaveSheetRequest(List.of(new FieldValueDto(stat, null, new BigDecimal(value)))));
  }

  @Test
  void theLinesAreTheStoredRuleLinesAndSumToTheTotalWithTheSourceChip() {
    own(franchise1, pool.get(0));
    clock.freeze(START.plusSeconds(60));
    save("m1", pool.get(0).poolPlayerId(), "runs", "30");
    save("m1", pool.get(0).poolPlayerId(), "fours", "3");

    BreakdownDto b = leaderboard.breakdown(roomId, user(manager), "m1", pool.get(0).poolPlayerId());

    assertThat(b.match().matchId()).isEqualTo("m1");
    assertThat(b.player().name()).isEqualTo(pool.get(0).name());
    assertThat(b.owner().id()).isEqualTo(franchise1);
    assertThat(b.chip()).isEqualTo("MANUAL");
    assertThat(b.lines()).isNotEmpty();
    BigDecimal sum =
        b.lines().stream().map(PointsLineDto::points).reduce(BigDecimal.ZERO, BigDecimal::add);
    assertThat(b.total()).isEqualByComparingTo(sum);
    assertThat(b.total()).isPositive();
    assertThat(b.lines()).extracting(PointsLineDto::label).doesNotContainNull();
  }

  @Test
  void aPlayerWithNoStoredRowHasANullTotalNoLinesAndNoChip() {
    BreakdownDto b = leaderboard.breakdown(roomId, user(manager), "m1", pool.get(4).poolPlayerId());

    assertThat(b.total()).isNull();
    assertThat(b.lines()).isEmpty();
    assertThat(b.chip()).isNull();
    assertThat(b.owner()).isNull();
  }

  @Test
  void anUnknownMatchOrPlayerIs404() {
    assertThatThrownBy(
            () -> leaderboard.breakdown(roomId, user(manager), "zz", pool.get(0).poolPlayerId()))
        .isInstanceOf(MatchRefusedException.class)
        .extracting(e -> ((MatchRefusedException) e).code())
        .isEqualTo("unknown_match");
    assertThatThrownBy(() -> leaderboard.breakdown(roomId, user(manager), "m1", UUID.randomUUID()))
        .isInstanceOf(MatchRefusedException.class)
        .extracting(e -> ((MatchRefusedException) e).code())
        .isEqualTo("unknown_player");
  }

  @Test
  void aCommissionerWithoutAFranchiseReadsAnyBreakdown() {
    own(franchise2, pool.get(1));
    clock.freeze(START.plusSeconds(60));
    save("m1", pool.get(1).poolPlayerId(), "runs", "12");

    BreakdownDto b =
        leaderboard.breakdown(roomId, user(commissioner), "m1", pool.get(1).poolPlayerId());

    assertThat(b.total()).isNotNull();
    assertThat(b.owner().id()).isEqualTo(franchise2);
  }
}
