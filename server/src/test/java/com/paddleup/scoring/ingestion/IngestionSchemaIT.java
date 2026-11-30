package com.paddleup.scoring.ingestion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paddleup.scoring.ScoringFixtures;
import com.paddleup.support.AbstractPostgresIT;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;

/** AC-13, AC-15: the ingestion tables exist, run records are append-only, one alert per player. */
class IngestionSchemaIT extends AbstractPostgresIT {

  @Autowired JdbcTemplate jdbc;

  private UUID run(UUID dataset, String outcome) {
    UUID id = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO ingest_runs (id, dataset_id, trigger_kind, started_at, outcome)"
            + " VALUES (?, ?, 'nightly', now(), ?)",
        id,
        dataset,
        outcome);
    return id;
  }

  @Test
  void theMigrationCreatesTheTables() {
    assertThat(
            jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables WHERE table_schema = 'public'",
                String.class))
        .contains(
            "ingest_runs",
            "ingest_run_matches",
            "ingest_match_state",
            "ingest_fetches",
            "ingest_player_maps",
            "ingest_alerts",
            "ingest_held_rows");
  }

  @Test
  void aRunningRowMayBeUpdatedAndEndedThenNothingChangesIt() {
    UUID dataset = new ScoringFixtures(jdbc).dataset();
    UUID run = run(dataset, "running");

    jdbc.update("UPDATE ingest_runs SET provider_calls = 2 WHERE id = ?", run);
    jdbc.update("UPDATE ingest_runs SET outcome = 'ok', ended_at = now() WHERE id = ?", run);

    assertThatThrownBy(
            () -> jdbc.update("UPDATE ingest_runs SET provider_calls = 9 WHERE id = ?", run))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("append-only");
    assertThatThrownBy(() -> jdbc.update("DELETE FROM ingest_runs WHERE id = ?", run))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("append-only");
    assertThatThrownBy(() -> jdbc.update("TRUNCATE ingest_runs CASCADE"))
        .isInstanceOf(DataAccessException.class);
  }

  @Test
  void aRunningRowCannotBeDeleted() {
    UUID run = run(new ScoringFixtures(jdbc).dataset(), "running");

    assertThatThrownBy(() -> jdbc.update("DELETE FROM ingest_runs WHERE id = ?", run))
        .isInstanceOf(DataAccessException.class);
  }

  @Test
  void onlyOneRunIsActivePerDatasetButEndedAndRefusedRunsPile() {
    UUID dataset = new ScoringFixtures(jdbc).dataset();
    UUID other = new ScoringFixtures(jdbc).dataset();
    UUID first = run(dataset, "running");

    assertThatThrownBy(() -> run(dataset, "running")).isInstanceOf(DataAccessException.class);
    run(other, "running");
    run(dataset, "refused");
    run(dataset, "refused");
    jdbc.update("UPDATE ingest_runs SET outcome = 'interrupted' WHERE id = ?", first);
    run(dataset, "running");
  }

  @Test
  void runMatchRowsCannotBeChangedOrRemoved() {
    UUID run = run(new ScoringFixtures(jdbc).dataset(), "running");
    jdbc.update(
        "INSERT INTO ingest_run_matches (run_id, match_id, result) VALUES (?, 'm1', 'applied')",
        run);

    assertThatThrownBy(
            () ->
                jdbc.update(
                    "UPDATE ingest_run_matches SET result = 'failed' WHERE run_id = ?", run))
        .isInstanceOf(DataAccessException.class)
        .hasMessageContaining("append-only");
    assertThatThrownBy(() -> jdbc.update("DELETE FROM ingest_run_matches WHERE run_id = ?", run))
        .isInstanceOf(DataAccessException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "INSERT INTO ingest_run_matches (run_id, match_id, result) VALUES (?, 'm2', 'bogus')",
                    run))
        .isInstanceOf(DataAccessException.class);
  }

  private void alert(UUID dataset, String kind, String player, String match) {
    jdbc.update(
        "INSERT INTO ingest_alerts (id, dataset_id, kind, provider_player_id, match_id, reason,"
            + " created_at) VALUES (?, ?, ?, ?, ?, 'r', now())",
        UUID.randomUUID(),
        dataset,
        kind,
        player,
        match);
  }

  @Test
  void oneUnmappedAlertEverPerPlayerEvenAfterDismissalAndOneInvalidAlertPerPlayerMatch() {
    UUID dataset = new ScoringFixtures(jdbc).dataset();
    alert(dataset, "unmapped", "p-1", "m1");

    assertThatThrownBy(() -> alert(dataset, "unmapped", "p-1", "m2"))
        .isInstanceOf(DataAccessException.class);
    jdbc.update("UPDATE ingest_alerts SET status = 'dismissed' WHERE dataset_id = ?", dataset);
    assertThatThrownBy(() -> alert(dataset, "unmapped", "p-1", "m3"))
        .isInstanceOf(DataAccessException.class);
    alert(dataset, "unmapped", "p-2", "m1");
    alert(dataset, "invalid_row", "p-1", "m1");
    alert(dataset, "invalid_row", "p-1", "m2");
    assertThatThrownBy(() -> alert(dataset, "invalid_row", "p-1", "m1"))
        .isInstanceOf(DataAccessException.class);
  }

  @Test
  void aHeldRowAndAFetchRespectTheirSizeCaps() {
    UUID dataset = new ScoringFixtures(jdbc).dataset();
    UUID alertId = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO ingest_alerts (id, dataset_id, kind, provider_player_id, match_id, reason,"
            + " created_at) VALUES (?, ?, 'unmapped', 'p', 'm', 'r', now())",
        alertId,
        dataset);
    jdbc.update(
        "INSERT INTO scoring_matches (dataset_id, match_id, starts_at) VALUES (?, 'm', now())",
        dataset);

    String big = "{\"x\":\"" + "a".repeat(17_000) + "\"}";
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "INSERT INTO ingest_held_rows (dataset_id, match_id, provider_player_id, raw,"
                        + " reason, alert_id, held_at) VALUES (?, 'm', 'p', ?::jsonb, 'r', ?, now())",
                    dataset,
                    big,
                    alertId))
        .isInstanceOf(DataAccessException.class);
    assertThatThrownBy(
            () ->
                jdbc.update(
                    "INSERT INTO ingest_fetches (adapter_key, external_match_id, sheet, completed,"
                        + " fetched_at) VALUES ('k', 'm', ?::jsonb, true, now())",
                    "{\"x\":\"" + "a".repeat(262_200) + "\"}"))
        .isInstanceOf(DataAccessException.class);
    assertThat(
            List.of(
                jdbc.queryForObject(
                    "SELECT count(*) FROM ingest_held_rows WHERE dataset_id = ?",
                    Integer.class,
                    dataset)))
        .containsExactly(0);
  }
}
