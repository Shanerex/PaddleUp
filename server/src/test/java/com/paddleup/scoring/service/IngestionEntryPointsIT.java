package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.packs.dto.StatSheetDto;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** AC-3: the nightly and the on-demand run are one code path and give one result. */
class IngestionEntryPointsIT extends AbstractIngestionIT {

  @Autowired IngestionService service;

  UserId admin;

  @BeforeEach
  void setUp() {
    admin = new UserId(userId(new Person(ADMIN_EMAIL, signIn(ADMIN_EMAIL))));
    adapter.knowPlayer("x-1", "pv-1").knowPlayer("x-2", "pv-2");
    adapter.serve(
        "m1",
        new StatSheetDto(
            "m1",
            List.of(line("x-1", "2", "6"), line("x-2", "1", "0")),
            true,
            day.minus(Duration.ofDays(1))));
  }

  private List<String> storedStats(UUID dataset) {
    return jdbc.queryForList(
        "SELECT p.provider_player_id || ':' || v.stat || ':' || v.event_type || ':' || v.value"
            + " FROM scoring_stat_values v JOIN season_players p ON p.id = v.season_player_id"
            + " WHERE v.dataset_id = ? ORDER BY 1",
        String.class,
        dataset);
  }

  private List<String> totals(UUID room) {
    return jdbc.queryForList(
        "SELECT p.name || ':' || sp.total FROM scoring_points sp"
            + " JOIN room_pool_players p ON p.id = sp.pool_player_id"
            + " WHERE sp.room_id = ? AND sp.match_id = 'm1' ORDER BY 1",
        String.class,
        room);
  }

  @Test
  void aNightlyAndAnOnDemandRunOverOneFixtureGiveTheSameStatsOnePointsRowEachAndEqualTotals() {
    UUID nightlyDataset = newDataset();
    UUID nightlyRoom = roomOn(person());
    UUID demandDataset = newDataset();
    UUID demandRoom = roomOn(person());
    match(nightlyDataset, "m1");
    match(demandDataset, "m1");

    service.triggerNightly(nightlyDataset).orElseThrow();
    service.triggerAdmin(admin, demandDataset, List.of("m1"));

    assertThat(storedStats(nightlyDataset)).isNotEmpty().isEqualTo(storedStats(demandDataset));
    assertThat(totals(nightlyRoom)).hasSize(2).isEqualTo(totals(demandRoom));
    assertThat(
            count(
                "SELECT count(*) FROM (SELECT room_id, match_id, pool_player_id FROM scoring_points"
                    + " WHERE room_id IN (?, ?) GROUP BY 1, 2, 3 HAVING count(*) > 1) d",
                nightlyRoom,
                demandRoom))
        .isZero();
  }

  @Test
  void runningBothOverTheSameDatasetChangesNothingTheSecondTime() {
    UUID dataset = newDataset();
    UUID room = roomOn(person());
    match(dataset, "m1");
    service.triggerNightly(dataset).orElseThrow();
    List<String> stats = storedStats(dataset);
    List<String> totals = totals(room);

    clock.advance(Duration.ofMinutes(20));
    var again = service.triggerAdmin(admin, dataset, List.of("m1"));

    assertThat(again.unchanged()).isEqualTo(1);
    assertThat(storedStats(dataset)).isEqualTo(stats);
    assertThat(totals(room)).isEqualTo(totals);
    assertThat(totals)
        .allSatisfy(t -> assertThat(new BigDecimal(t.substring(t.indexOf(':') + 1))).isPositive());
  }
}
