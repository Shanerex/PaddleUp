package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.packs.dto.StatSheetDto;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** AC-10: setting fetch-reuse to 0 turns reuse off. */
@TestPropertySource(properties = "paddleup.ingestion.fetch-reuse=0s")
class FetchReuseOffIT extends AbstractIngestionIT {

  @Autowired IngestionService service;

  @Test
  void everyRunMakesItsOwnProviderCall() {
    UUID first = newDataset();
    roomOn(person());
    UUID second = newDataset();
    roomOn(person());
    adapter.knowPlayer("x-1", "pv-1");
    for (UUID dataset : List.of(first, second)) {
      match(dataset, "m1");
    }
    adapter.serve(
        "m1",
        new StatSheetDto(
            "m1", List.of(line("x-1", "2", "6")), true, day.minus(Duration.ofDays(1))));

    var a = service.triggerNightly(first).orElseThrow();
    var b = service.triggerNightly(second).orElseThrow();

    assertThat(adapter.calls()).isEqualTo(2);
    assertThat(a.providerCalls()).isEqualTo(1);
    assertThat(b.providerCalls()).isEqualTo(1);
    assertThat(b.reusedFetches()).isZero();
  }
}
