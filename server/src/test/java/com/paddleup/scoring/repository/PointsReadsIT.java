package com.paddleup.scoring.repository;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.scoring.ScoringFixtures;
import com.paddleup.scoring.dto.PointsLineDto;
import com.paddleup.scoring.model.PointsRow;
import com.paddleup.scoring.model.PointsTotal;
import com.paddleup.support.AbstractPostgresIT;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;

/** AC-1, AC-2, AC-6: the room-wide totals read and one player's rows across matches. */
class PointsReadsIT extends AbstractPostgresIT {

  static final Instant NOW = Instant.parse("2027-03-01T10:00:00Z");

  @Autowired JdbcTemplate jdbc;
  @Autowired PointsRepository points;

  private static PointsRow row(UUID player, String total) {
    return new PointsRow(
        player,
        new BigDecimal(total),
        List.of(new PointsLineDto("r", "Rule", new BigDecimal(total))),
        1,
        NOW);
  }

  @Test
  void totalsByRoomListsEveryStoredRowWithoutLinesAndOnlyForThatRoom() {
    var fx = new ScoringFixtures(jdbc);
    UUID room = fx.room();
    UUID other = fx.room();
    UUID a = UUID.randomUUID();
    UUID b = UUID.randomUUID();
    points.replace(room, "m1", List.of(row(a, "12.5"), row(b, "3")));
    points.replace(room, "m2", List.of(row(a, "7")));
    points.replace(other, "m1", List.of(row(a, "99")));

    List<PointsTotal> totals = points.totalsByRoom(room);

    assertThat(totals)
        .extracting(PointsTotal::matchId, PointsTotal::poolPlayerId)
        .containsExactlyInAnyOrder(
            org.assertj.core.groups.Tuple.tuple("m1", a),
            org.assertj.core.groups.Tuple.tuple("m1", b),
            org.assertj.core.groups.Tuple.tuple("m2", a));
    assertThat(totals.stream().filter(t -> t.matchId().equals("m1") && t.poolPlayerId().equals(a)))
        .singleElement()
        .satisfies(t -> assertThat(t.total()).isEqualByComparingTo("12.5"));
    assertThat(points.totalsByRoom(UUID.randomUUID())).isEmpty();
  }

  @Test
  void forPlayerReturnsThatPlayersRowsByMatchWithLines() {
    var fx = new ScoringFixtures(jdbc);
    UUID room = fx.room();
    UUID a = UUID.randomUUID();
    UUID b = UUID.randomUUID();
    points.replace(room, "m1", List.of(row(a, "12.5"), row(b, "3")));
    points.replace(room, "m2", List.of(row(a, "7")));
    points.replace(room, "m3", List.of(row(b, "1")));

    Map<String, PointsRow> rows = points.forPlayer(room, a);

    assertThat(rows.keySet()).containsExactlyInAnyOrder("m1", "m2");
    assertThat(rows.get("m1").total()).isEqualByComparingTo("12.5");
    assertThat(rows.get("m1").lines()).hasSize(1);
    assertThat(points.forPlayer(room, UUID.randomUUID())).isEmpty();
  }
}
