package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.scoring.dto.FieldValueDto;
import com.paddleup.scoring.dto.SaveSheetRequest;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** AC-11: ingestion never touches a manual value and re-running it changes nothing. */
class MatchApplierOverrideIT extends AbstractIngestionIT {

  @Autowired MatchApplier applier;
  @Autowired ManualStatsService manual;

  UUID dataset;
  UUID room;
  UUID poolPlayer;
  Person commissioner;

  @BeforeEach
  void setUp() {
    dataset = newDataset();
    commissioner = person();
    room = roomOn(commissioner);
    match(dataset, "m1");
    UUID season = seasonPlayer(dataset, "pv-1");
    poolPlayer =
        port.players(room).stream()
            .filter(p -> season.equals(p.sourcePlayerId()))
            .findFirst()
            .orElseThrow()
            .poolPlayerId();
  }

  private void ingest(String assists, String saves) {
    UUID run = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO ingest_runs (id, dataset_id, trigger_kind, started_at, outcome)"
            + " VALUES (?, ?, 'nightly', now(), 'interrupted')",
        run,
        dataset);
    applier.apply(dataset, "m1", sheet("m1", line("pv-1", assists, saves)), run);
  }

  private BigDecimal total() {
    return jdbc.queryForObject(
        "SELECT total FROM scoring_points WHERE room_id = ? AND pool_player_id = ?",
        BigDecimal.class,
        room,
        poolPlayer);
  }

  private int logEntries() {
    return count("SELECT count(*) FROM scoring_override_log WHERE room_id = ?", room);
  }

  @Test
  void anOverriddenFieldKeepsItsValueAndPointsWhileOtherFieldsUpdate() {
    ingest("2", "6");
    manual.save(
        room,
        new UserId(userId(commissioner)),
        "m1",
        poolPlayer,
        new SaveSheetRequest(List.of(new FieldValueDto("assists", null, new BigDecimal("5")))));
    BigDecimal afterSave = total();
    int log = logEntries();

    ingest("9", "8");

    assertThat(count("SELECT count(*) FROM scoring_stat_overrides WHERE room_id = ?", room))
        .isEqualTo(1);
    assertThat(
            jdbc.queryForObject(
                "SELECT value FROM scoring_stat_overrides WHERE room_id = ?",
                BigDecimal.class,
                room))
        .isEqualByComparingTo("5");
    assertThat(
            jdbc.queryForObject(
                "SELECT value FROM scoring_stat_values WHERE dataset_id = ? AND stat = 'assists'",
                BigDecimal.class,
                dataset))
        .isEqualByComparingTo("9");
    BigDecimal expected = scoring.evaluate(room, "m1", poolPlayer, true).total();
    assertThat(total()).isEqualByComparingTo(expected);
    assertThat(total()).isNotEqualByComparingTo(afterSave);
    assertThat(scoring.evaluate(room, "m1", poolPlayer, true).lines().toString()).contains("5");
    assertThat(logEntries()).isEqualTo(log);
  }

  @Test
  void runningTheSameDataTwiceLeavesTotalsPointRowsAndTheOverrideLogUnchanged() {
    ingest("2", "6");
    manual.save(
        room,
        new UserId(userId(commissioner)),
        "m1",
        poolPlayer,
        new SaveSheetRequest(List.of(new FieldValueDto("saves", null, new BigDecimal("7")))));
    ingest("4", "9");
    List<String> rows = pointRows(room, "m1");
    int log = logEntries();

    ingest("4", "9");
    ingest("4", "9");

    assertThat(pointRows(room, "m1")).isEqualTo(rows);
    assertThat(logEntries()).isEqualTo(log);
  }
}
