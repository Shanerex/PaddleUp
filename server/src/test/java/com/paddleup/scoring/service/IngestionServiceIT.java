package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.scoring.dto.IngestionRunDto;
import com.paddleup.scoring.exception.MatchRefusedException;
import com.paddleup.scoring.exception.RunRefusedException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** AC-9, AC-14: one run per dataset, refusals are recorded, and a killed run is picked up again. */
class IngestionServiceIT extends AbstractIngestionIT {

  /** Stands in for the process dying: not an Exception, so nothing in the run catches it. */
  static class Killed extends Error {}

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

  private void serve(String matchId) {
    adapter.serve(
        matchId,
        new StatSheetDto(
            matchId, List.of(line("x-1", "2", "6")), true, day.minus(Duration.ofDays(1))));
  }

  @Test
  void anUnknownMatchIsRefusedWithNoRunAndNoProviderCall() {
    int before = count("SELECT count(*) FROM ingest_runs");

    assertThatThrownBy(() -> service.triggerAdmin(admin, dataset, List.of("nope")))
        .isInstanceOf(MatchRefusedException.class);

    assertThat(count("SELECT count(*) FROM ingest_runs")).isEqualTo(before);
    assertThat(adapter.calls()).isZero();
  }

  @Test
  void aSecondTriggerDuringARunIsRefusedNamingTheActiveRunAndTheRefusalIsRecorded()
      throws Exception {
    match(dataset, "m1");
    serve("m1");
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    adapter.onFetch(
        id -> {
          entered.countDown();
          try {
            release.await(30, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        });
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      Future<IngestionRunDto> first =
          pool.submit(() -> service.triggerAdmin(admin, dataset, List.of("m1")));
      assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();
      UUID active = jdbcActiveRun();

      assertThatThrownBy(() -> service.triggerAdmin(admin, dataset, List.of("m1")))
          .isInstanceOfSatisfying(
              RunRefusedException.class,
              e -> {
                assertThat(e.code()).isEqualTo("run_active");
                assertThat(e.runId()).isEqualTo(active);
                assertThat(e.rateLimited()).isFalse();
                var refused = service.run(jdbcLatestRefused());
                assertThat(refused.outcome()).isEqualTo("refused");
                assertThat(refused.refusal()).isEqualTo("run_active");
                assertThat(refused.refused()).isEqualTo(1);
                assertThat(refused.matches()).hasSize(1);
              });
      release.countDown();
      assertThat(first.get(30, TimeUnit.SECONDS).outcome()).isEqualTo("ok");
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
    assertThat(
            count(
                "SELECT count(*) FROM ingest_runs WHERE dataset_id = ? AND outcome = 'ok'",
                dataset))
        .isEqualTo(1);
  }

  @Test
  void twoSimultaneousTriggersStartExactlyOneRun() throws Exception {
    match(dataset, "m1");
    serve("m1");
    var entered = new CountDownLatch(1);
    var release = new CountDownLatch(1);
    adapter.onFetch(
        id -> {
          entered.countDown();
          try {
            release.await(30, TimeUnit.SECONDS);
          } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
          }
        });
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      List<Future<IngestionRunDto>> both = new ArrayList<>();
      for (int i = 0; i < 2; i++) {
        both.add(pool.submit(() -> service.triggerAdmin(admin, dataset, List.of("m1"))));
      }
      assertThat(entered.await(30, TimeUnit.SECONDS)).isTrue();
      Future<IngestionRunDto> loser =
          both.stream().filter(f -> waitDone(f)).findFirst().orElseThrow();
      assertThatThrownBy(() -> loser.get(5, TimeUnit.SECONDS))
          .isInstanceOf(ExecutionException.class)
          .hasCauseInstanceOf(RunRefusedException.class);
      release.countDown();
      Future<IngestionRunDto> winner = both.get(0) == loser ? both.get(1) : both.get(0);
      assertThat(winner.get(30, TimeUnit.SECONDS).outcome()).isEqualTo("ok");
    } finally {
      release.countDown();
      pool.shutdownNow();
    }
    assertThat(
            count(
                "SELECT count(*) FROM ingest_runs WHERE dataset_id = ? AND outcome = 'ok'",
                dataset))
        .isEqualTo(1);
    assertThat(
            count(
                "SELECT count(*) FROM ingest_runs WHERE dataset_id = ? AND outcome = 'refused'",
                dataset))
        .isEqualTo(1);
    assertThat(adapter.calls()).isEqualTo(1);
  }

  private static boolean waitDone(Future<?> f) {
    try {
      f.get(10, TimeUnit.SECONDS);
      return true;
    } catch (ExecutionException e) {
      return true;
    } catch (Exception e) {
      return false;
    }
  }

  private UUID jdbcActiveRun() {
    return jdbc.queryForObject(
        "SELECT id FROM ingest_runs WHERE dataset_id = ? AND outcome = 'running'",
        UUID.class,
        dataset);
  }

  private UUID jdbcLatestRefused() {
    return jdbc.queryForObject(
        "SELECT id FROM ingest_runs WHERE dataset_id = ? AND outcome = 'refused'"
            + " ORDER BY started_at DESC, id LIMIT 1",
        UUID.class,
        dataset);
  }

  @Test
  void aKilledRunIsInterruptedAtBootAndTheNextRunLeavesNoDuplicateRows() {
    match(dataset, "m1");
    match(dataset, "m2");
    serve("m1");
    serve("m2");
    adapter.onFetch(
        id -> {
          if (id.equals("m2")) {
            throw new Killed();
          }
        });

    assertThatThrownBy(() -> service.triggerNightly(dataset)).isInstanceOf(Killed.class);

    assertThat(
            count(
                "SELECT count(*) FROM ingest_runs WHERE dataset_id = ? AND outcome = 'running'",
                dataset))
        .isEqualTo(1);
    assertThatThrownBy(() -> service.triggerAdmin(admin, dataset, List.of("m2")))
        .isInstanceOfSatisfying(
            RunRefusedException.class, e -> assertThat(e.code()).isEqualTo("run_active"));
    adapter.onFetch(id -> {});

    assertThat(service.interruptStaleRuns()).isGreaterThanOrEqualTo(1);
    clock.advance(Duration.ofMinutes(20));
    IngestionRunDto next = service.triggerNightly(dataset).orElseThrow();

    assertThat(next.outcome()).isEqualTo("ok");
    assertThat(
            count(
                "SELECT count(*) FROM ingest_runs WHERE dataset_id = ? AND outcome = 'interrupted'",
                dataset))
        .isEqualTo(1);
    assertThat(
            count(
                "SELECT count(*) FROM scoring_stat_values WHERE dataset_id = ? AND match_id = 'm1'",
                dataset))
        .isEqualTo(2);
    assertThat(
            count(
                "SELECT count(*) FROM scoring_stat_values WHERE dataset_id = ? AND match_id = 'm2'",
                dataset))
        .isEqualTo(2);
    assertThat(
            count(
                "SELECT count(*) FROM scoring_points WHERE room_id = ? AND match_id = 'm1'", room))
        .isEqualTo(1);
    assertThat(
            count(
                "SELECT count(*) FROM scoring_points WHERE room_id = ? AND match_id = 'm2'", room))
        .isEqualTo(1);
  }

  @Test
  void theRunRecordHoldsTriggerActorAndTimes() {
    match(dataset, "m1");
    serve("m1");

    IngestionRunDto run = service.triggerAdmin(admin, dataset, List.of("m1"));

    assertThat(run.trigger()).isEqualTo("on_demand");
    assertThat(run.actor()).isEqualTo(admin.value());
    assertThat(run.startedAt()).isEqualTo(day);
    assertThat(run.endedAt()).isEqualTo(day);
    assertThat(service.run(run.id()).matches()).hasSize(1);
    assertThat(service.runs(10)).isNotEmpty().allSatisfy(r -> assertThat(r.matches()).isNull());
  }
}
