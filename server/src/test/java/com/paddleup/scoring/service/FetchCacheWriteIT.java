package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.scoring.dto.IngestionRunDto;
import com.paddleup.scoring.repository.IngestFetchRepository;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/** CR-9: the reuse cache is only a cache; failing to write it never fails a fetch already paid. */
class FetchCacheWriteIT extends AbstractIngestionIT {

  @Autowired IngestionService service;
  @MockitoSpyBean IngestFetchRepository fetches;

  @Test
  void aCacheWriteFailureStillAppliesTheFetchedSheetAndCountsTheCall() {
    UUID dataset = newDataset();
    UUID room = roomOn(person());
    adapter.knowPlayer("x-1", "pv-1");
    match(dataset, "m1");
    adapter.serve(
        "m1",
        new StatSheetDto(
            "m1", List.of(line("x-1", "2", "6")), true, day.minus(Duration.ofDays(1))));
    doThrow(new DataAccessResourceFailureException("db down"))
        .when(fetches)
        .upsert(any(), any(), any(), any(), any());

    IngestionRunDto run = service.triggerNightly(dataset).orElseThrow();

    assertThat(run.providerCalls()).isEqualTo(1);
    assertThat(service.run(run.id()).matches())
        .singleElement()
        .satisfies(m -> assertThat(m.result()).isEqualTo("applied"));
    assertThat(pointRows(room, "m1")).hasSize(1);
    assertThat(adapter.calls()).isEqualTo(1);
  }
}
