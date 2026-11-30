package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.scoring.dto.IngestionRunDto;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** AC-10, AC-7: one real match is fetched once, whichever dataset version or room asks. */
class FetchSourceIT extends AbstractIngestionIT {

  @Autowired IngestionService service;

  UUID first;
  UUID second;
  Person commissionerA;
  Person commissionerB;
  UUID roomA;
  UUID roomB;

  @BeforeEach
  void setUp() {
    first = newDataset();
    commissionerA = person();
    roomA = roomOn(commissionerA);
    second = newDataset();
    commissionerB = person();
    roomB = roomOn(commissionerB);
    adapter.knowPlayer("x-1", "pv-1");
    for (UUID dataset : List.of(first, second)) {
      match(dataset, "m1");
    }
    adapter.serve(
        "m1",
        new StatSheetDto(
            "m1", List.of(line("x-1", "2", "6")), true, day.minus(Duration.ofDays(1))));
  }

  @Test
  void twoRoomsOnTwoDatasetVersionsWithTheSameMatchMakeOneProviderCallAndBothUpdate() {
    IngestionRunDto a = service.triggerNightly(first).orElseThrow();
    IngestionRunDto b = service.triggerNightly(second).orElseThrow();

    assertThat(adapter.calls()).isEqualTo(1);
    assertThat(a.providerCalls()).isEqualTo(1);
    assertThat(a.reusedFetches()).isZero();
    assertThat(b.providerCalls()).isZero();
    assertThat(b.reusedFetches()).isEqualTo(1);
    assertThat(service.run(b.id()).matches())
        .singleElement()
        .satisfies(
            m -> {
              assertThat(m.reused()).isTrue();
              assertThat(m.result()).isEqualTo("applied");
            });
    assertThat(pointRows(roomA, "m1")).hasSize(1);
    assertThat(pointRows(roomB, "m1")).hasSize(1);
  }

  @Test
  void aSecondRoomsCommissionerRunInsideTheWindowCostsThatRoomNoBudget() {
    service.triggerNightly(first).orElseThrow();

    IngestionRunDto run = service.triggerForRoom(new UserId(userId(commissionerB)), roomB, "m1");

    assertThat(run.providerCalls()).isZero();
    assertThat(run.reusedFetches()).isEqualTo(1);
    assertThat(
            count(
                "SELECT COALESCE(sum(provider_calls), 0) FROM ingest_runs WHERE room_id = ?",
                roomB))
        .isZero();
    assertThat(adapter.calls()).isEqualTo(1);
    assertThat(pointRows(roomB, "m1")).hasSize(1);
  }

  @Test
  void aReuseCostsNothingAgainstTheRunCapOrTheDailyBudget() {
    service.triggerNightly(first).orElseThrow();
    int before =
        count(
            "SELECT COALESCE(sum(provider_calls), 0) FROM ingest_runs WHERE started_at >= ?",
            java.sql.Timestamp.from(IngestionBudget.dayStart(day)));

    service.triggerNightly(second).orElseThrow();

    assertThat(
            count(
                "SELECT COALESCE(sum(provider_calls), 0) FROM ingest_runs WHERE started_at >= ?",
                java.sql.Timestamp.from(IngestionBudget.dayStart(day))))
        .isEqualTo(before);
  }

  @Test
  void aSheetOlderThanTheWindowIsFetchedAgain() {
    service.triggerNightly(first).orElseThrow();
    clock.advance(Duration.ofMinutes(16));

    IngestionRunDto b = service.triggerNightly(second).orElseThrow();

    assertThat(adapter.calls()).isEqualTo(2);
    assertThat(b.providerCalls()).isEqualTo(1);
    assertThat(b.reusedFetches()).isZero();
  }

  @Test
  void aNotCompletedSheetIsReusedToo() {
    adapter.serve("m1", new StatSheetDto("m1", List.of(), false, null));
    service.triggerNightly(first).orElseThrow();

    IngestionRunDto b = service.triggerNightly(second).orElseThrow();

    assertThat(adapter.calls()).isEqualTo(1);
    assertThat(b.notCompleted()).isEqualTo(1);
    assertThat(b.reusedFetches()).isEqualTo(1);
  }
}
