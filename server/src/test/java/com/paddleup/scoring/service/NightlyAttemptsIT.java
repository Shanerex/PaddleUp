package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.packs.dto.StatSheetDto;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** CR-21: only nightly looks count toward nightly-attempts; on-demand looks do not. */
class NightlyAttemptsIT extends AbstractIngestionIT {

  @Autowired IngestionService service;

  UUID dataset;
  UserId admin;

  @BeforeEach
  void setUp() {
    dataset = newDataset();
    roomOn(person());
    admin = new UserId(userId(new Person(ADMIN_EMAIL, signIn(ADMIN_EMAIL))));
    match(dataset, "m1");
    adapter.serve("m1", new StatSheetDto("m1", List.of(), false, null));
  }

  private int attempts() {
    return count(
        "SELECT attempts FROM ingest_match_state WHERE dataset_id = ? AND match_id = 'm1'",
        dataset);
  }

  @Test
  void aMatchCheckedManyTimesOnDemandWhileLiveStillGetsItsNightlyLooks() {
    for (int i = 0; i < 7; i++) {
      service.triggerAdmin(admin, dataset, List.of("m1"));
      clock.advance(Duration.ofMinutes(20));
    }
    assertThat(attempts()).isZero();

    var nightly = service.triggerNightly(dataset);

    assertThat(nightly).isPresent();
    assertThat(nightly.get().notCompleted()).isEqualTo(1);
    assertThat(attempts()).isEqualTo(1);
  }

  @Test
  void nightlyLooksStillStopAfterTheConfiguredLimit() {
    for (int night = 0; night < 5; night++) {
      assertThat(service.triggerNightly(dataset)).isPresent();
      clock.advance(Duration.ofDays(1));
    }

    assertThat(attempts()).isEqualTo(5);
    assertThat(service.triggerNightly(dataset)).isEmpty();
  }
}
