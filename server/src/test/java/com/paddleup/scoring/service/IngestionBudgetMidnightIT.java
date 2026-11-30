package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.scoring.model.IngestRun;
import com.paddleup.scoring.repository.IngestRunRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** CR-16: a call is charged to the UTC day it was made, not the day its run started. */
@TestPropertySource(
    properties = {"paddleup.ingestion.daily-calls=3", "paddleup.ingestion.nightly-reserve=0"})
class IngestionBudgetMidnightIT extends AbstractIngestionIT {

  @Autowired IngestionBudget budget;
  @Autowired IngestRunRepository runs;

  private UUID start(UUID dataset, Instant at) {
    UUID id = UUID.randomUUID();
    assertThat(runs.insertRunning(id, dataset, IngestRun.Trigger.NIGHTLY, null, null, at)).isTrue();
    return id;
  }

  @Test
  void callsMadeAfterMidnightCountAgainstTheNewDayEvenWhenTheRunStartedBefore() {
    UUID dataset = newDataset();
    Instant midnight = IngestionBudget.dayStart(day).plus(Duration.ofDays(500));
    clock.freeze(midnight.minus(Duration.ofMinutes(1)));
    UUID run = start(dataset, clock.instant());
    clock.freeze(midnight.plus(Duration.ofMinutes(1)));

    for (int i = 0; i < 3; i++) {
      assertThat(budget.spendCall(run)).isEmpty();
    }
    runs.finish(run, IngestRun.Outcome.OK, clock.instant(), java.util.List.of(), null);

    UUID next = start(dataset, clock.instant());
    Optional<String> refusal = budget.spendCall(next);
    assertThat(refusal).contains(IngestionBudget.DAILY_BUDGET);
    assertThat(runs.callsBetween(midnight.minus(Duration.ofDays(1)), midnight)).isZero();
  }
}
