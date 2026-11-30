package com.paddleup.scoring.config;

import jakarta.annotation.PreDestroy;
import org.springframework.scheduling.annotation.SchedulingConfigurer;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.config.ScheduledTaskRegistrar;
import org.springframework.stereotype.Component;

/**
 * Gives every {@code @Scheduled} job in scoring its own thread. Spring would otherwise pick a
 * scheduler bean for them, and the auction clock's single thread (which the bid timer needs free)
 * is one. Not a bean on purpose: no other part of the app can inject it by type.
 */
@Component
class IngestionSchedulingConfig implements SchedulingConfigurer {

  private final ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();

  IngestionSchedulingConfig() {
    scheduler.setPoolSize(1);
    scheduler.setThreadNamePrefix("ingestion-");
    scheduler.setDaemon(true);
    scheduler.initialize();
  }

  @Override
  public void configureTasks(ScheduledTaskRegistrar registrar) {
    registrar.setTaskScheduler(scheduler);
  }

  @PreDestroy
  void stop() {
    scheduler.shutdown();
  }
}
