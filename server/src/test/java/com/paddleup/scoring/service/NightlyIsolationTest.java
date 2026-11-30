package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.paddleup.rooms.service.ScoringRoomPort;
import com.paddleup.scoring.repository.IngestRunRepository;
import com.paddleup.scoring.repository.IngestStateRepository;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;

/** CR-24: one dataset that throws must not stop the nightly run for the datasets after it. */
class NightlyIsolationTest {

  @Test
  void aFailingDatasetIsLoggedAndTheNextOneStillGetsItsRun() {
    UUID bad = UUID.randomUUID();
    UUID good = UUID.randomUUID();
    var states = mock(IngestStateRepository.class);
    var roomPort = mock(ScoringRoomPort.class);
    when(states.datasetsWithMatches()).thenReturn(List.of(bad, good));
    when(roomPort.roomsOnDataset(bad)).thenThrow(new IllegalStateException("boom"));
    when(roomPort.roomsOnDataset(good)).thenReturn(List.of());
    var service =
        new IngestionService(
            mock(IngestRunRepository.class),
            states,
            mock(IngestionBudget.class),
            mock(IngestionRunner.class),
            mock(IngestionExecutor.class),
            roomPort,
            null,
            mock(PlatformTransactionManager.class),
            Clock.systemUTC(),
            new org.springframework.boot.context.properties.bind.Binder(
                    new org.springframework.boot.context.properties.source
                        .MapConfigurationPropertySource(
                        java.util.Map.of("paddleup.ingestion.enabled", "true")))
                .bindOrCreate(
                    "paddleup.ingestion", com.paddleup.scoring.config.IngestionProperties.class));

    var runs = service.triggerNightly();

    assertThat(runs).isEmpty();
    verify(roomPort).roomsOnDataset(good);
  }
}
