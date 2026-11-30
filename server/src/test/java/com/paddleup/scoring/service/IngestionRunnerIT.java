package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.scoring.dto.IngestionRunDto;
import com.paddleup.scoring.dto.RunMatchResultDto;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** AC-3, AC-4: which matches a run looks at, and what it reports for each. */
class IngestionRunnerIT extends AbstractIngestionIT {

  @Autowired IngestionService service;

  UUID dataset;
  UUID room;
  UserId admin;

  @BeforeEach
  void setUp() {
    dataset = newDataset();
    room = roomOn(person());
    admin = new UserId(userId(new Person(ADMIN_EMAIL, signIn(ADMIN_EMAIL))));
    adapter.knowPlayer("x-1", "pv-1");
  }

  private void applied(String matchId, Duration completedAgo) {
    jdbc.update(
        "INSERT INTO ingest_match_state (dataset_id, match_id, status, completed_at, attempts)"
            + " VALUES (?, ?, 'applied', ?, 1)",
        dataset,
        matchId,
        java.sql.Timestamp.from(day.minus(completedAgo)));
  }

  private void serve(String matchId) {
    adapter.serve(
        matchId,
        new StatSheetDto(
            matchId, List.of(line("x-1", "2", "6")), true, day.minus(Duration.ofDays(1))));
  }

  private Map<String, String> results(IngestionRunDto run) {
    return run.matches().stream()
        .collect(Collectors.toMap(RunMatchResultDto::matchId, RunMatchResultDto::result));
  }

  @Test
  void aNightlyRunRefetchesAMatchCompletedSixDaysAgoAndSkipsOneCompletedEightDaysAgo() {
    match(dataset, "m6");
    match(dataset, "m8");
    match(dataset, "new");
    applied("m6", Duration.ofDays(6));
    applied("m8", Duration.ofDays(8));
    List.of("m6", "m8", "new").forEach(this::serve);

    IngestionRunDto run = service.triggerNightly(dataset).orElseThrow();

    assertThat(run.outcome()).isEqualTo("ok");
    assertThat(results(run)).containsOnlyKeys("m6", "new");
    assertThat(adapter.calls()).isEqualTo(2);
    assertThat(run.providerCalls()).isEqualTo(2);
  }

  @Test
  void anOnDemandRunRefetchesTheEightDayMatch() {
    match(dataset, "m8");
    applied("m8", Duration.ofDays(8));
    serve("m8");

    IngestionRunDto run = service.triggerAdmin(admin, dataset, List.of("m8"));

    assertThat(results(run)).containsOnlyKeys("m8");
    assertThat(results(run).get("m8")).isEqualTo("applied");
    assertThat(adapter.calls()).isEqualTo(1);
  }

  @Test
  void aMatchNotCompletedAtTheProviderStoresNothingAndTheRunReportsItThenItIsDueAgain() {
    match(dataset, "open");
    adapter.serve("open", new StatSheetDto("open", List.of(line("x-1", "2", "6")), false, null));

    IngestionRunDto run = service.triggerNightly(dataset).orElseThrow();

    assertThat(results(run)).containsEntry("open", "not_completed");
    assertThat(run.notCompleted()).isEqualTo(1);
    assertThat(run.outcome()).isEqualTo("ok");
    assertThat(count("SELECT count(*) FROM scoring_stat_values WHERE dataset_id = ?", dataset))
        .isZero();
    assertThat(count("SELECT count(*) FROM scoring_points WHERE room_id = ?", room)).isZero();
    assertThat(
            jdbc.queryForObject(
                "SELECT status FROM ingest_match_state WHERE dataset_id = ? AND match_id = 'open'",
                String.class,
                dataset))
        .isEqualTo("not_completed");

    clock.advance(Duration.ofMinutes(20));
    assertThat(service.triggerNightly(dataset)).isPresent();
  }

  @Test
  void aMatchThatHasNotStartedIsNotDueAndNeedsNoRun() {
    matchStats.upsertMatch(dataset, "later", day.plus(Duration.ofDays(2)));
    serve("later");

    assertThat(service.triggerNightly(dataset)).isEmpty();
    assertThat(adapter.calls()).isZero();
  }

  @Test
  void aDatasetWithNoRoomsOrNoProviderGetsNoNightlyRun() {
    UUID lonely = newDataset();
    match(lonely, "m1");
    serve("m1");

    assertThat(service.triggerNightly(lonely)).isEmpty();
    assertThat(adapter.calls()).isZero();
  }

  @Test
  void selectionReadsOnlyTheDatasetMatchesNeverTheProvidersFixtureList() {
    match(dataset, "m1");
    serve("m1");
    serve("provider-only");

    var run = service.triggerNightly(dataset).orElseThrow();

    assertThat(results(run)).containsOnlyKeys("m1");
    assertThat(adapter.calls()).isEqualTo(1);
    assertThat(Instant.now()).isNotNull();
  }

  /** CR-2: the same match named twice is run once, not refused or failed on the run's key. */
  @Test
  void aMatchNamedTwiceInOneAdminRunIsRunOnce() {
    match(dataset, "m1");
    serve("m1");

    IngestionRunDto run = service.triggerAdmin(admin, dataset, List.of("m1", "m1"));

    assertThat(run.outcome()).isEqualTo("ok");
    assertThat(run.matches()).hasSize(1);
    assertThat(adapter.calls()).isEqualTo(1);
  }

  /** CR-3: mapping each stat line to a canonical id is a lookup, not a counted provider call. */
  @Test
  void mappingEveryLineOfASheetCostsNoProviderCall() {
    match(dataset, "m1");
    adapter.serve(
        "m1",
        new StatSheetDto(
            "m1",
            List.of(line("x-1", "2", "6"), line("x-1", "2", "6"), line("x-1", "2", "6")),
            true,
            day.minus(Duration.ofDays(1))));

    IngestionRunDto run = service.triggerAdmin(admin, dataset, List.of("m1"));

    assertThat(run.providerCalls()).isEqualTo(1);
    assertThat(adapter.calls()).isEqualTo(1);
  }

  private void looked(String matchId, String status, int attempts) {
    jdbc.update(
        "INSERT INTO ingest_match_state (dataset_id, match_id, status, attempts)"
            + " VALUES (?, ?, ?, ?)",
        dataset,
        matchId,
        status,
        attempts);
  }

  /** CR-4: a match that keeps failing or never completes stops being retried nightly. */
  @Test
  void aNightlyRunStopsRetryingAMatchAfterTheAttemptLimitButAnAdminRunStillCanAndNewOnesGoFirst() {
    match(dataset, "stuck");
    match(dataset, "failing");
    match(dataset, "open");
    match(dataset, "zfresh");
    looked("stuck", "not_completed", 5);
    looked("failing", "failed", 5);
    looked("open", "not_completed", 4);
    serve("zfresh");
    serve("open");
    serve("stuck");
    List<String> order = new java.util.ArrayList<>();
    adapter.onFetch(order::add);

    IngestionRunDto run = service.triggerNightly(dataset).orElseThrow();

    assertThat(results(run)).containsOnlyKeys("zfresh", "open");
    assertThat(order).containsExactly("zfresh", "open");
    assertThat(adapter.calls()).isEqualTo(2);

    clock.advance(Duration.ofMinutes(20));
    IngestionRunDto manual = service.triggerAdmin(admin, dataset, List.of("stuck"));
    assertThat(results(manual)).containsEntry("stuck", "applied");
  }

  private String stateOf(String matchId) {
    return jdbc.queryForObject(
        "SELECT status FROM ingest_match_state WHERE dataset_id = ? AND match_id = ?",
        String.class,
        dataset,
        matchId);
  }

  /** CR-15: a later failed look at an applied match must not unapply it. */
  @Test
  void aFailedRefetchOfAnAppliedMatchLeavesItAppliedAndStillInTheNightlyWindow() {
    match(dataset, "m1");
    serve("m1");
    assertThat(service.triggerNightly(dataset).orElseThrow().outcome()).isEqualTo("ok");
    assertThat(stateOf("m1")).isEqualTo("applied");

    clock.advance(Duration.ofMinutes(20));
    adapter.failNext(new com.paddleup.packs.exception.AdapterCallException(false, "provider 500"));
    IngestionRunDto run = service.triggerNightly(dataset).orElseThrow();

    assertThat(results(run)).containsEntry("m1", "failed");
    assertThat(stateOf("m1")).isEqualTo("applied");
    clock.advance(Duration.ofMinutes(20));
    assertThat(service.triggerNightly(dataset)).isPresent();
  }

  @Test
  void aNotCompletedRefetchOfAnAppliedMatchLeavesItApplied() {
    match(dataset, "m1");
    serve("m1");
    service.triggerNightly(dataset).orElseThrow();
    clock.advance(Duration.ofMinutes(20));
    adapter.serve("m1", new StatSheetDto("m1", List.of(line("x-1", "2", "6")), false, null));

    IngestionRunDto run = service.triggerNightly(dataset).orElseThrow();

    assertThat(results(run)).containsEntry("m1", "not_completed");
    assertThat(stateOf("m1")).isEqualTo("applied");
  }
}
