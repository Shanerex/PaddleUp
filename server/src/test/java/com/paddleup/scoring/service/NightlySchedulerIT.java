package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;

import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * The nightly job never runs on the auction clock's single thread (the bid timer ticks there and
 * must not wait for ingestion work).
 */
@TestPropertySource(properties = "paddleup.ingestion.nightly-cron=* * * * * *")
class NightlySchedulerIT extends AbstractIngestionIT {

  @MockitoSpyBean IngestionService ingestion;

  @Test
  void theJobRunsOnItsOwnThreadNotTheAuctionClock() throws Exception {
    var thread = new CompletableFuture<String>();
    doAnswer(
            call -> {
              thread.complete(Thread.currentThread().getName());
              return List.of();
            })
        .when(ingestion)
        .triggerNightly();

    String name = thread.get(10, TimeUnit.SECONDS);

    assertThat(name).doesNotStartWith("auction-clock-").startsWith("ingestion-");
  }
}
