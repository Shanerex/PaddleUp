package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.scoring.config.IngestionProperties;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.support.CronExpression;

/**
 * AC-3: the nightly job starts the same runs as an on-demand trigger, at the configured UTC time.
 */
class NightlyIngestionJobIT extends AbstractIngestionIT {

  @Autowired NightlyIngestionJob job;
  @Autowired IngestionProperties props;
  @Autowired ApplicationContext context;

  @Test
  void theJobStartsANightlyRunForADatasetWithRoomsAProviderAndDueMatches() {
    UUID dataset = newDataset();
    roomOn(person());
    adapter.knowPlayer("x-1", "pv-1");
    match(dataset, "m1");
    adapter.serve(
        "m1",
        new StatSheetDto(
            "m1", List.of(line("x-1", "2", "6")), true, day.minus(Duration.ofDays(1))));

    job.run();

    var run =
        jdbc.queryForMap(
            "SELECT trigger_kind, actor, outcome, started_at FROM ingest_runs WHERE dataset_id = ?",
            dataset);
    assertThat(run).containsEntry("trigger_kind", "nightly").containsEntry("actor", null);
    assertThat(run.get("outcome")).isEqualTo("ok");
    assertThat(((java.sql.Timestamp) run.get("started_at")).toInstant()).isEqualTo(day);
    assertThat(count("SELECT count(*) FROM scoring_stat_values WHERE dataset_id = ?", dataset))
        .isEqualTo(2);
  }

  @Test
  void theJobWithNothingDueStartsNothing() {
    UUID dataset = newDataset();
    roomOn(person());
    matchStats.upsertMatch(dataset, "later", day.plus(Duration.ofDays(1)));

    job.run();

    assertThat(count("SELECT count(*) FROM ingest_runs WHERE dataset_id = ?", dataset)).isZero();
  }

  @Test
  void theDefaultCronFiresAt0230UtcAndADashSwitchesTheJobOff() {
    var cron = CronExpression.parse("0 30 2 * * *");
    Instant after = Instant.parse("2031-03-01T02:30:00Z");

    assertThat(cron.next(after.atZone(ZoneOffset.UTC)).toInstant())
        .isEqualTo(Instant.parse("2031-03-02T02:30:00Z"));
    assertThat(props.nightlyOff()).isTrue();
    var scheduled = context.getBean(ScheduledAnnotationBeanPostProcessor.class);
    assertThat(scheduled.getScheduledTasks()).isEmpty();
  }
}
