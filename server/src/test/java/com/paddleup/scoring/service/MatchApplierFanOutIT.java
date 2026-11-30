package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** AC-10: a match applies to every room on its dataset atomically, and to no other room. */
class MatchApplierFanOutIT extends AbstractIngestionIT {

  @Autowired MatchApplier applier;

  private UUID aRun(UUID dataset) {
    UUID run = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO ingest_runs (id, dataset_id, trigger_kind, started_at, outcome)"
            + " VALUES (?, ?, 'nightly', now(), 'interrupted')",
        run,
        dataset);
    return run;
  }

  @Test
  void aMatchInTwoRoomsOfOneDatasetUpdatesBothAndARoomOnAnotherDatasetIsUntouched() {
    UUID first = newDataset();
    UUID roomA = roomOn(person());
    UUID roomB = roomOn(person());
    UUID second = newDataset();
    UUID roomC = roomOn(person());
    match(first, "m1");
    match(second, "m1");

    applier.apply(first, "m1", sheet("m1", line("pv-1", "2", "6")), aRun(first));

    assertThat(pointRows(roomA, "m1")).hasSize(1);
    assertThat(pointRows(roomB, "m1")).hasSize(1);
    assertThat(pointRows(roomC, "m1")).isEmpty();
    assertThat(count("SELECT count(*) FROM scoring_stat_values WHERE dataset_id = ?", second))
        .isZero();
  }

  @Test
  void aForcedRecomputeFailureLeavesThatMatchAsItWasAndOtherMatchesApply() {
    UUID dataset = newDataset();
    UUID room = roomOn(person());
    match(dataset, "m1");
    match(dataset, "m2");
    jdbc.execute(
        "CREATE OR REPLACE FUNCTION ingest_test_fail() RETURNS trigger AS $$ BEGIN"
            + " RAISE EXCEPTION 'forced'; END; $$ LANGUAGE plpgsql");
    jdbc.execute(
        "CREATE TRIGGER ingest_test_fail BEFORE INSERT ON scoring_points FOR EACH ROW"
            + " WHEN (NEW.match_id = 'm2') EXECUTE FUNCTION ingest_test_fail()");
    try {
      applier.apply(dataset, "m1", sheet("m1", line("pv-1", "2", "6")), aRun(dataset));
      assertThatThrownBy(
              () ->
                  applier.apply(
                      dataset,
                      "m2",
                      sheet("m2", line("pv-1", "1", "0"), line("zz-1", "1", "0")),
                      aRun(dataset)))
          .hasMessageContaining("forced");
    } finally {
      jdbc.execute("DROP TRIGGER ingest_test_fail ON scoring_points");
    }

    assertThat(pointRows(room, "m1")).hasSize(1);
    assertThat(pointRows(room, "m2")).isEmpty();
    assertThat(
            count(
                "SELECT count(*) FROM scoring_stat_values WHERE dataset_id = ? AND match_id = 'm2'",
                dataset))
        .isZero();
    assertThat(
            count(
                "SELECT count(*) FROM ingest_held_rows WHERE dataset_id = ? AND match_id = 'm2'",
                dataset))
        .isZero();
    assertThat(count("SELECT count(*) FROM ingest_alerts WHERE dataset_id = ?", dataset)).isZero();
    assertThat(
            count(
                "SELECT count(*) FROM ingest_match_state WHERE dataset_id = ? AND match_id = 'm2'",
                dataset))
        .isZero();

    applier.apply(dataset, "m2", sheet("m2", line("pv-1", "1", "0")), aRun(dataset));
    assertThat(pointRows(room, "m2")).hasSize(1);
  }
}
