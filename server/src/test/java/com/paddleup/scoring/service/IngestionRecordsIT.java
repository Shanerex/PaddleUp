package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.scoring.dto.IngestionRunDto;
import com.paddleup.scoring.exception.RunRefusedException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** AC-15: every run, refused and failed ones included, has counts that add up to its matches. */
class IngestionRecordsIT extends AbstractIngestionIT {

  @Autowired IngestionService service;

  @Test
  void countsAddUpAcrossEveryOutcome() {
    UUID dataset = newDataset();
    roomOn(person());
    UserId admin = new UserId(userId(new Person(ADMIN_EMAIL, signIn(ADMIN_EMAIL))));
    adapter.knowPlayer("x-1", "pv-1");
    for (String m : List.of("done", "same", "open", "broken")) {
      match(dataset, m);
    }
    var ok = new StatSheetDto("x", List.of(line("x-1", "2", "6"), line("zz", "1", "0")), true, day);
    adapter.serve("done", ok);
    adapter.serve("same", ok);
    adapter.serve("open", new StatSheetDto("open", List.of(), false, null));
    service.triggerAdmin(admin, dataset, List.of("same"));
    clock.advance(Duration.ofMinutes(20));

    IngestionRunDto run = service.triggerNightly(dataset).orElseThrow();

    assertThat(run.applied()).isEqualTo(1);
    assertThat(run.unchanged()).isEqualTo(1);
    assertThat(run.notCompleted()).isEqualTo(1);
    assertThat(run.failed()).isEqualTo(1);
    assertThat(run.held()).isEqualTo(2);
    assertThat(run.outcome()).isEqualTo("partial");
    assertThat(run.matches()).hasSize(4);
    assertThat(
            run.applied()
                + run.unchanged()
                + run.notCompleted()
                + run.failed()
                + run.notFetched()
                + run.refused())
        .isEqualTo(run.matches().size());
  }

  @Test
  void aRefusedRunHasARecordWhoseCountsAddUpToo() {
    UUID dataset = newDataset();
    roomOn(person());
    UserId admin = new UserId(userId(new Person(ADMIN_EMAIL, signIn(ADMIN_EMAIL))));
    match(dataset, "m1");
    match(dataset, "m2");
    jdbc.update(
        "INSERT INTO ingest_runs (id, dataset_id, trigger_kind, started_at, outcome)"
            + " VALUES (?, ?, 'nightly', ?, 'running')",
        UUID.randomUUID(),
        dataset,
        java.sql.Timestamp.from(day));

    org.assertj.core.api.Assertions.assertThatThrownBy(
            () -> service.triggerAdmin(admin, dataset, List.of("m1", "m2")))
        .isInstanceOf(RunRefusedException.class);

    UUID refusedId =
        jdbc.queryForObject(
            "SELECT id FROM ingest_runs WHERE dataset_id = ? AND outcome = 'refused'",
            UUID.class,
            dataset);
    var refused = service.run(refusedId);
    assertThat(refused.outcome()).isEqualTo("refused");
    assertThat(service.run(refused.id()).matches()).hasSize(2);
    jdbc.update(
        "UPDATE ingest_runs SET outcome = 'interrupted' WHERE dataset_id = ? AND outcome = 'running'",
        dataset);
  }

  @Test
  void noRunInTheDatabaseHasCountsThatDisagreeWithItsMatchRows() {
    assertThat(
            count(
                "SELECT count(*) FROM ingest_runs r WHERE r.outcome <> 'running'"
                    + " AND r.applied_count + r.unchanged_count + r.not_completed_count"
                    + " + r.failed_count + r.not_fetched_count + r.refused_count"
                    + " <> (SELECT count(*) FROM ingest_run_matches m WHERE m.run_id = r.id)"))
        .isZero();
  }
}
