package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.packs.exception.AdapterCallException;
import com.paddleup.scoring.dto.IngestionRunDto;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/**
 * CR-27: once the provider says the day's quota is gone the run stops: no retry, no further call,
 * the matches it never reached are listed as not fetched and use up no nightly attempt.
 */
class ProviderQuotaIT extends AbstractIngestionIT {

  @Autowired IngestionService service;

  UUID dataset;

  @BeforeEach
  void setUp() {
    dataset = newDataset();
    roomOn(person());
    adapter.knowPlayer("x-1", "pv-1");
    for (String id : List.of("m1", "m2", "m3")) {
      match(dataset, id);
      adapter.serve(id, sheet(id, line("x-1", "2", "6")));
    }
  }

  private int attemptsUsed() {
    return jdbc.queryForObject(
        "SELECT coalesce(sum(attempts), 0) FROM ingest_match_state WHERE dataset_id = ?",
        Integer.class,
        dataset);
  }

  private int stateRows(String status) {
    return count(
        "SELECT count(*) FROM ingest_match_state WHERE dataset_id = ? AND status = ?",
        dataset,
        status);
  }

  @Test
  void aQuotaAnswerStopsTheRunAfterOneCallWithNoRetryAndNoAttemptUsed() {
    adapter.failNext(AdapterCallException.quotaExhausted("provider daily quota reached"));

    IngestionRunDto run = service.triggerNightly(dataset).orElseThrow();

    assertThat(adapter.calls()).isEqualTo(1);
    assertThat(run.providerCalls()).isEqualTo(1);
    assertThat(sleeper.waits).isEmpty();
    assertThat(run.failed()).isZero();
    assertThat(run.applied()).isZero();
    assertThat(run.outcome()).isEqualTo("partial");
    assertThat(run.notFetchedMatches()).containsExactlyInAnyOrder("m1", "m2", "m3");
    assertThat(attemptsUsed()).isZero();
    assertThat(stateRows("failed")).isZero();
  }

  @Test
  void aTransientErrorIsStillRetriedButAQuotaAnswerAfterOneIsNot() {
    adapter.failNext(new AdapterCallException(true, "provider timed out"));
    adapter.failNext(AdapterCallException.quotaExhausted("provider daily quota reached"));

    IngestionRunDto run = service.triggerNightly(dataset).orElseThrow();

    assertThat(adapter.calls()).isEqualTo(2);
    assertThat(sleeper.waits).containsExactly(Duration.ofSeconds(1));
    assertThat(run.notFetchedMatches()).containsExactlyInAnyOrder("m1", "m2", "m3");
    assertThat(attemptsUsed()).isZero();
  }

  @Test
  void theNextRunOnceTheQuotaIsBackAppliesEveryMatch() {
    adapter.failNext(AdapterCallException.quotaExhausted("provider daily quota reached"));
    service.triggerNightly(dataset).orElseThrow();
    clock.advance(Duration.ofMinutes(30));

    IngestionRunDto next = service.triggerNightly(dataset).orElseThrow();

    assertThat(next.outcome()).isEqualTo("ok");
    assertThat(next.applied()).isEqualTo(3);
    assertThat(stateRows("applied")).isEqualTo(3);
  }
}
