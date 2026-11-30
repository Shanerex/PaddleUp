package com.paddleup.scoring.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * The nightly ingestion trigger. The time is {@code paddleup.ingestion.nightly-cron} in UTC; the
 * value {@code -} turns the job off. It only starts runs ({@link IngestionService#triggerNightly}),
 * which go through the same path as an on-demand run. Not a bean unless {@code
 * paddleup.ingestion.enabled} is true, so with ingestion off nothing is scheduled.
 */
@Component
@ConditionalOnProperty(name = "paddleup.ingestion.enabled", havingValue = "true")
class NightlyIngestionJob {

  private static final Logger log = LoggerFactory.getLogger(NightlyIngestionJob.class);

  private final IngestionService ingestion;

  NightlyIngestionJob(IngestionService ingestion) {
    this.ingestion = ingestion;
  }

  @Scheduled(cron = "${paddleup.ingestion.nightly-cron:0 30 2 * * *}", zone = "UTC")
  void run() {
    try {
      int started = ingestion.triggerNightly().size();
      log.info("nightly ingestion started {} run(s)", started);
    } catch (RuntimeException e) {
      log.error("nightly ingestion could not start: {}", e.getClass().getSimpleName());
    }
  }
}
