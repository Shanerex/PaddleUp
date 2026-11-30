package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.scoring.exception.RunRefusedException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** CR-20: with no provider key a run is refused before any call is budgeted or attempt counted. */
class ProviderAvailabilityIT extends AbstractIngestionIT {

  @Autowired IngestionService service;

  UUID dataset;
  UserId admin;

  @BeforeEach
  void setUp() {
    dataset = newDataset();
    roomOn(person());
    admin = new UserId(userId(new Person(ADMIN_EMAIL, signIn(ADMIN_EMAIL))));
    adapter.knowPlayer("x-1", "pv-1");
    match(dataset, "m1");
    adapter.serve(
        "m1",
        new StatSheetDto(
            "m1", List.of(line("x-1", "2", "6")), true, day.minus(Duration.ofDays(1))));
    adapter.setAvailable(false);
  }

  @Test
  void anOnDemandRunWithoutAKeyIsRefusedAsNoProviderAndSpendsNothing() {
    assertThatThrownBy(() -> service.triggerAdmin(admin, dataset, List.of("m1")))
        .isInstanceOfSatisfying(
            RunRefusedException.class, e -> assertThat(e.code()).isEqualTo("no_provider"));

    assertThat(adapter.calls()).isZero();
    assertThat(
            count(
                "SELECT count(*) FROM ingest_calls c JOIN ingest_runs r ON r.id = c.run_id"
                    + " WHERE r.dataset_id = ?",
                dataset))
        .isZero();
    assertThat(count("SELECT count(*) FROM ingest_match_state WHERE dataset_id = ?", dataset))
        .isZero();
  }

  @Test
  void theNightlyJobSkipsADatasetWithoutAKeyAndBurnsNoAttempt() {
    for (int night = 0; night < 8; night++) {
      assertThat(service.triggerNightly(dataset)).isEmpty();
      clock.advance(Duration.ofDays(1));
    }

    assertThat(adapter.calls()).isZero();
    assertThat(count("SELECT count(*) FROM ingest_match_state WHERE dataset_id = ?", dataset))
        .isZero();

    adapter.setAvailable(true);
    var run = service.triggerNightly(dataset).orElseThrow();
    assertThat(run.outcome()).isEqualTo("ok");
    assertThat(run.applied()).isEqualTo(1);
  }
}
