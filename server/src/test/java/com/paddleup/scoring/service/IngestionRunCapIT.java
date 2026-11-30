package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.scoring.dto.IngestionRunDto;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** AC-8: one run is capped at its call budget and ends partial naming what it left. */
@TestPropertySource(properties = "paddleup.ingestion.run-call-cap=2")
class IngestionRunCapIT extends AbstractIngestionIT {

  @Autowired IngestionService service;

  @Test
  void withACapOfTwoAndFiveMatchesDueTwoAreFetchedAndTheRunIsPartialListingTheOtherThree() {
    UUID dataset = newDataset();
    roomOn(person());
    adapter.knowPlayer("x-1", "pv-1");
    for (String m : List.of("m1", "m2", "m3", "m4", "m5")) {
      match(dataset, m);
      adapter.serve(
          m,
          new StatSheetDto(m, List.of(line("x-1", "2", "6")), true, day.minus(Duration.ofDays(1))));
    }

    IngestionRunDto run = service.triggerNightly(dataset).orElseThrow();

    assertThat(run.outcome()).isEqualTo("partial");
    assertThat(run.providerCalls()).isEqualTo(2);
    assertThat(run.applied()).isEqualTo(2);
    assertThat(run.notFetched()).isEqualTo(3);
    assertThat(run.notFetchedMatches()).containsExactly("m3", "m4", "m5");
    assertThat(adapter.calls()).isEqualTo(2);
    assertThat(run.matches()).hasSize(5);
  }
}
