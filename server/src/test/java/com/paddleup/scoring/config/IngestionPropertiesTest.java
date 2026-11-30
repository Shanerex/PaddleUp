package com.paddleup.scoring.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;

class IngestionPropertiesTest {

  private static IngestionProperties bind(Map<String, String> values) {
    return new Binder(new MapConfigurationPropertySource(values))
        .bindOrCreate("paddleup.ingestion", IngestionProperties.class);
  }

  @Test
  void theDefaultsAreTheAgreedLimits() {
    var p = bind(Map.of());

    assertThat(p.nightlyCron()).isEqualTo("0 30 2 * * *");
    assertThat(p.refetchDays()).isEqualTo(7);
    assertThat(p.commissionerCooldown()).isEqualTo(Duration.ofMinutes(15));
    assertThat(p.fetchReuse()).isEqualTo(Duration.ofMinutes(15));
    assertThat(p.roomDailyCalls()).isEqualTo(10);
    assertThat(p.dailyCalls()).isEqualTo(100);
    assertThat(p.nightlyReserve()).isEqualTo(40);
    assertThat(p.onDemandDailyCalls()).isEqualTo(60);
    assertThat(p.runCallCap()).isEqualTo(30);
    assertThat(p.retries()).isEqualTo(3);
    assertThat(p.backoff())
        .containsExactly(Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(4));
    assertThat(p.sync()).isFalse();
    assertThat(p.enabled()).isFalse();
    assertThat(p.nightlyOff()).isFalse();
  }

  @Test
  void aDashTurnsTheNightlyJobOff() {
    assertThat(bind(Map.of("paddleup.ingestion.nightly-cron", "-")).nightlyOff()).isTrue();
  }

  @Test
  void theBackoffRepeatsItsLastWait() {
    var p = bind(Map.of());

    assertThat(p.backoffFor(1)).isEqualTo(Duration.ofSeconds(1));
    assertThat(p.backoffFor(3)).isEqualTo(Duration.ofSeconds(4));
    assertThat(p.backoffFor(9)).isEqualTo(Duration.ofSeconds(4));
  }

  @Test
  void badValuesAreRefused() {
    for (var bad :
        java.util.List.of(
            Map.of("paddleup.ingestion.nightly-cron", "not a cron"),
            Map.of("paddleup.ingestion.refetch-days", "0"),
            Map.of("paddleup.ingestion.commissioner-cooldown", "-1s"),
            Map.of("paddleup.ingestion.room-daily-calls", "0"),
            Map.of(
                "paddleup.ingestion.daily-calls", "10", "paddleup.ingestion.nightly-reserve", "11"),
            Map.of("paddleup.ingestion.run-call-cap", "0"),
            Map.of("paddleup.ingestion.retries", "-1"),
            Map.of("paddleup.ingestion.backoff", "1s,-2s"))) {
      assertThatThrownBy(() -> bind(bad))
          .as(bad.toString())
          .hasRootCauseInstanceOf(IllegalArgumentException.class);
    }
  }

  @Test
  void fetchReuseZeroIsAllowed() {
    assertThat(bind(Map.of("paddleup.ingestion.fetch-reuse", "0s")).fetchReuse()).isZero();
  }
}
