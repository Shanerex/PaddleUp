package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paddleup.scoring.dto.MatchFranchiseDto;
import com.paddleup.scoring.dto.MatchViewDto;
import com.paddleup.scoring.exception.MatchRefusedException;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** AC-9: every franchise's points in one match, and the caller's players. */
class LeaderboardMatchViewIT extends LeaderboardIT {

  @Test
  void franchisesListBestFirstWithTheirScorerCountAndTheSumEqualsTheOwnedRows() {
    own(franchise1, pool.get(0), pool.get(1));
    own(franchise2, pool.get(2));
    points("m1", pool.get(0), "3");
    points("m1", pool.get(1), "2.5");
    points("m1", pool.get(2), "9");
    points("m1", pool.get(3), "70");
    points("m2", pool.get(0), "100");

    MatchViewDto view = leaderboard.match(roomId, user(manager), "m1");

    assertThat(view.match().matchId()).isEqualTo("m1");
    assertThat(view.match().n()).isEqualTo(1);
    assertThat(view.franchises())
        .extracting(MatchFranchiseDto::franchiseId)
        .containsExactly(franchise2, franchise1);
    assertThat(view.franchises()).extracting(MatchFranchiseDto::rank).containsExactly(1, 2);
    assertThat(view.franchises()).extracting(MatchFranchiseDto::scorers).containsExactly(1, 2);
    assertThat(view.franchises()).extracting(MatchFranchiseDto::mine).containsExactly(false, true);
    BigDecimal sum =
        view.franchises().stream()
            .map(MatchFranchiseDto::points)
            .reduce(BigDecimal.ZERO, BigDecimal::add);
    assertThat(sum)
        .isEqualByComparingTo(
            jdbc.queryForObject(
                "SELECT sum(total) FROM scoring_points WHERE room_id = ? AND match_id = 'm1'"
                    + " AND pool_player_id IN (?, ?, ?)",
                BigDecimal.class,
                roomId,
                pool.get(0).poolPlayerId(),
                pool.get(1).poolPlayerId(),
                pool.get(2).poolPlayerId()));
  }

  @Test
  void equalPointsShareARankAndListByFranchiseName() {
    own(franchise1, pool.get(0));
    own(franchise2, pool.get(1));
    points("m1", pool.get(0), "4");
    points("m1", pool.get(1), "4");

    MatchViewDto view = leaderboard.match(roomId, user(manager), "m1");

    assertThat(view.franchises()).extracting(MatchFranchiseDto::rank).containsExactly(1, 1);
    assertThat(view.franchises())
        .extracting(MatchFranchiseDto::name)
        .isSortedAccordingTo(String.CASE_INSENSITIVE_ORDER);
  }

  @Test
  void theCallersPlayersWithARowListBestFirstAndAreEmptyWithoutAFranchise() {
    own(franchise1, pool.get(0), pool.get(1), pool.get(4));
    own(franchise2, pool.get(2));
    points("m1", pool.get(0), "3");
    points("m1", pool.get(1), "8");
    points("m1", pool.get(2), "9");

    MatchViewDto mine = leaderboard.match(roomId, user(manager), "m1");

    assertThat(mine.mine()).hasSize(2);
    assertThat(mine.mine().get(0).poolPlayerId()).isEqualTo(pool.get(1).poolPlayerId());
    assertThat(mine.mine().get(0).name()).isEqualTo(pool.get(1).name());
    assertThat(mine.mine().get(0).role()).isEqualTo(pool.get(1).role());
    assertThat(mine.mine().get(0).points()).isEqualByComparingTo("8");
    assertThat(mine.mine().get(1).poolPlayerId()).isEqualTo(pool.get(0).poolPlayerId());

    assertThat(leaderboard.match(roomId, user(commissioner), "m1").mine()).isEmpty();
    assertThat(leaderboard.match(roomId, user(commissioner), "m1").franchises()).hasSize(2);
  }

  @Test
  void anUnknownMatchIs404AndAKnownOneWithNoRowsIsEmpty() {
    assertThatThrownBy(() -> leaderboard.match(roomId, user(manager), "zz"))
        .isInstanceOf(MatchRefusedException.class)
        .extracting(e -> ((MatchRefusedException) e).code())
        .isEqualTo("unknown_match");

    MatchViewDto empty = leaderboard.match(roomId, user(manager), "m2");
    assertThat(empty.match().matchId()).isEqualTo("m2");
    assertThat(empty.match().n()).isEqualTo(2);
    assertThat(empty.franchises()).isEmpty();
    assertThat(empty.mine()).isEmpty();
  }

  @Test
  void aClearedMatchGoesEmptyOnTheNextRead() {
    own(franchise1, pool.get(0));
    points("m1", pool.get(0), "3");
    assertThat(leaderboard.match(roomId, user(manager), "m1").franchises()).hasSize(2);

    clearPoints("m1");

    MatchViewDto view = leaderboard.match(roomId, user(manager), "m1");
    assertThat(view.franchises()).isEmpty();
    assertThat(view.mine()).isEmpty();
  }
}
