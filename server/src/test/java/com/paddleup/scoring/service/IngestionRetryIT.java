package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.packs.exception.AdapterCallException;
import com.paddleup.scoring.dto.IngestionRunDto;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** AC-14: transient provider errors are retried with backoff, then the match is left failed. */
class IngestionRetryIT extends AbstractIngestionIT {

  @Autowired IngestionService service;

  UUID dataset;
  UUID room;

  @BeforeEach
  void setUp() {
    dataset = newDataset();
    room = roomOn(person());
    adapter.knowPlayer("x-1", "pv-1");
  }

  private void serve(String matchId) {
    adapter.serve(
        matchId,
        new StatSheetDto(
            matchId, List.of(line("x-1", "2", "6")), true, day.minus(Duration.ofDays(1))));
  }

  private static AdapterCallException transientError() {
    return new AdapterCallException(true, "provider timed out");
  }

  private String status(String matchId) {
    return jdbc.queryForObject(
        "SELECT status FROM ingest_match_state WHERE dataset_id = ? AND match_id = ?",
        String.class,
        dataset,
        matchId);
  }

  @Test
  void threeTransientErrorsThenSuccessAppliesTheMatchWithTheBackoffWaited() {
    match(dataset, "m1");
    serve("m1");
    for (int i = 0; i < 3; i++) {
      adapter.failNext(transientError());
    }

    IngestionRunDto run = service.triggerNightly(dataset).orElseThrow();

    assertThat(run.outcome()).isEqualTo("ok");
    assertThat(run.applied()).isEqualTo(1);
    assertThat(run.providerCalls()).isEqualTo(4);
    assertThat(adapter.calls()).isEqualTo(4);
    assertThat(sleeper.waits)
        .containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(4));
    assertThat(status("m1")).isEqualTo("applied");
  }

  @Test
  void errorsBeyondTheLimitLeaveTheMatchFailedTheRunFailedAndTheNextRunAppliesIt() {
    match(dataset, "m1");
    serve("m1");
    for (int i = 0; i < 4; i++) {
      adapter.failNext(transientError());
    }

    IngestionRunDto run = service.triggerNightly(dataset).orElseThrow();

    assertThat(run.outcome()).isEqualTo("failed");
    assertThat(run.failed()).isEqualTo(1);
    assertThat(adapter.calls()).isEqualTo(4);
    assertThat(status("m1")).isEqualTo("failed");
    assertThat(count("SELECT count(*) FROM scoring_stat_values WHERE dataset_id = ?", dataset))
        .isZero();

    clock.advance(Duration.ofMinutes(30));
    IngestionRunDto next = service.triggerNightly(dataset).orElseThrow();

    assertThat(next.outcome()).isEqualTo("ok");
    assertThat(next.applied()).isEqualTo(1);
    assertThat(status("m1")).isEqualTo("applied");
  }

  @Test
  void aPermanentErrorIsNotRetriedAndOneFailedMatchMakesTheRunPartial() {
    match(dataset, "bad");
    match(dataset, "good");
    serve("good");
    adapter.failNext(new AdapterCallException(false, "provider refused the request"));

    IngestionRunDto run = service.triggerNightly(dataset).orElseThrow();

    assertThat(run.outcome()).isEqualTo("partial");
    assertThat(run.failed()).isEqualTo(1);
    assertThat(run.applied()).isEqualTo(1);
    assertThat(sleeper.waits).isEmpty();
    assertThat(status("bad")).isEqualTo("failed");
    assertThat(status("good")).isEqualTo("applied");
  }

  @Test
  void anUnexpectedAdapterErrorFailsTheMatchAndNeverThrowsOutOfTheRun() {
    match(dataset, "m1");
    serve("m1");
    adapter.onFetch(
        id -> {
          throw new IllegalStateException("surprise");
        });

    IngestionRunDto run = service.triggerNightly(dataset).orElseThrow();

    assertThat(run.outcome()).isEqualTo("failed");
    assertThat(sleeper.waits).isEmpty();
    assertThat(adapter.calls()).isEqualTo(1);
  }
}
