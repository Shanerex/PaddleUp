package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;
import org.springframework.scheduling.config.CronTask;
import org.springframework.test.context.TestPropertySource;

/** AC-3: with a cron configured the nightly job is scheduled on that expression. */
@TestPropertySource(properties = "paddleup.ingestion.nightly-cron=0 30 2 * * *")
class NightlyScheduleIT extends AbstractIngestionIT {

  @Autowired ApplicationContext context;

  @Test
  void theJobIsScheduledOnTheConfiguredCron() {
    var tasks =
        context.getBean(ScheduledAnnotationBeanPostProcessor.class).getScheduledTasks().stream()
            .map(t -> t.getTask())
            .filter(t -> t instanceof CronTask)
            .map(t -> (CronTask) t)
            .toList();

    assertThat(tasks).extracting(CronTask::getExpression).contains("0 30 2 * * *");
  }
}
