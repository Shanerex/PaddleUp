package com.paddleup.scoring.config;

import com.paddleup.scoring.service.Sleeper;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** Scoring settings: the ingestion limits and the nightly schedule. */
@Configuration
@EnableConfigurationProperties(IngestionProperties.class)
@EnableScheduling
class ScoringConfig {

  @Bean
  Sleeper retrySleeper() {
    return duration -> Thread.sleep(duration);
  }
}
