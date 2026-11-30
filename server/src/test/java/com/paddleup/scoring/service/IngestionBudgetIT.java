package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.scoring.dto.IngestionRunDto;
import com.paddleup.scoring.exception.RunRefusedException;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;

/** AC-7, AC-8: the shared free quota cannot be drained. */
@TestPropertySource(
    properties = {
      "paddleup.ingestion.room-daily-calls=2",
      "paddleup.ingestion.daily-calls=6",
      "paddleup.ingestion.nightly-reserve=2"
    })
class IngestionBudgetIT extends AbstractIngestionIT {

  @Autowired IngestionService service;

  UUID dataset;
  Person commissioner;
  UUID room;
  UserId admin;

  @BeforeEach
  void setUp() {
    dataset = newDataset();
    commissioner = person();
    room = roomOn(commissioner);
    admin = new UserId(userId(new Person(ADMIN_EMAIL, signIn(ADMIN_EMAIL))));
    adapter.knowPlayer("x-1", "pv-1");
  }

  private void serve(String... matchIds) {
    for (String matchId : matchIds) {
      match(dataset, matchId);
      adapter.serve(
          matchId,
          new StatSheetDto(
              matchId, List.of(line("x-1", "2", "6")), true, day.minus(Duration.ofDays(1))));
    }
  }

  private IngestionRunDto asCommissioner(String matchId) {
    return service.triggerForRoom(new UserId(userId(commissioner)), room, matchId);
  }

  @Test
  void aSecondCommissionerRunInsideTheCooldownIsRefusedWithTheRetryTimeAndNoProviderCall() {
    serve("m1", "m2");
    IngestionRunDto first = asCommissioner("m1");
    int calls = adapter.calls();

    clock.advance(Duration.ofMinutes(5));
    assertThatThrownBy(() -> asCommissioner("m2"))
        .isInstanceOfSatisfying(
            RunRefusedException.class,
            e -> {
              assertThat(e.code()).isEqualTo("cooldown");
              assertThat(e.retryAt()).isEqualTo(first.startedAt().plus(Duration.ofMinutes(15)));
              assertThat(e.rateLimited()).isTrue();
            });

    assertThat(adapter.calls()).isEqualTo(calls);
    clock.advance(Duration.ofMinutes(10));
    assertThat(asCommissioner("m2").outcome()).isEqualTo("ok");
  }

  @Test
  void aRoomOverItsDailyBudgetIsRefusedWhileAnotherRoomAndAnAdminStillRun() {
    UUID otherRoom = roomOn(person());
    serve("m1", "m2", "m3", "m4", "m5");
    asCommissioner("m1");
    clock.advance(Duration.ofMinutes(20));
    asCommissioner("m2");
    clock.advance(Duration.ofMinutes(20));
    int calls = adapter.calls();

    assertThatThrownBy(() -> asCommissioner("m3"))
        .isInstanceOfSatisfying(
            RunRefusedException.class,
            e -> {
              assertThat(e.code()).isEqualTo("room_budget");
              assertThat(e.retryAt())
                  .isEqualTo(
                      day.atZone(ZoneOffset.UTC)
                          .toLocalDate()
                          .plusDays(1)
                          .atStartOfDay(ZoneOffset.UTC)
                          .toInstant());
            });
    assertThat(adapter.calls()).isEqualTo(calls);

    assertThat(service.triggerAdmin(admin, dataset, List.of("m3")).outcome()).isEqualTo("ok");
    UUID commissionerOfOther =
        jdbc.queryForObject(
            "SELECT commissioner_user_id FROM rooms WHERE id = ?", UUID.class, otherRoom);
    assertThat(service.triggerForRoom(new UserId(commissionerOfOther), otherRoom, "m4").outcome())
        .isEqualTo("ok");
  }

  @Test
  void withTheSharedBudgetSpentByOnDemandRunsTheNightlyRunStillFetchesFromItsReserve() {
    serve("m1", "m2", "m3", "m4", "n1", "n2", "n3");
    for (String m : List.of("m1", "m2", "m3", "m4")) {
      assertThat(service.triggerAdmin(admin, dataset, List.of(m)).outcome()).isEqualTo("ok");
    }
    assertThatThrownBy(() -> service.triggerAdmin(admin, dataset, List.of("n1")))
        .isInstanceOfSatisfying(
            RunRefusedException.class, e -> assertThat(e.code()).isEqualTo("daily_budget"));
    assertThat(adapter.calls()).isEqualTo(4);

    jdbc.update("DELETE FROM ingest_match_state WHERE dataset_id = ?", dataset);
    IngestionRunDto nightly = service.triggerNightly(dataset).orElseThrow();

    assertThat(nightly.providerCalls()).isEqualTo(2);
    assertThat(nightly.outcome()).isEqualTo("partial");
    assertThat(nightly.notFetched()).isGreaterThan(0);
    assertThat(adapter.calls()).isEqualTo(6);
  }

  /** CR-22: the nightly run's own calls are not charged to the on-demand share. */
  @Test
  void nightlyCallsDoNotCountAgainstTheOnDemandShareButTheDailyTotalStaysCapped() {
    serve("n1", "n2", "n3", "n4");
    IngestionRunDto nightly = service.triggerNightly(dataset).orElseThrow();
    assertThat(nightly.providerCalls()).isEqualTo(4);
    serve("m1", "m2", "m3");

    assertThat(service.triggerAdmin(admin, dataset, List.of("m1")).outcome()).isEqualTo("ok");
    assertThat(service.triggerAdmin(admin, dataset, List.of("m2")).outcome()).isEqualTo("ok");

    assertThatThrownBy(() -> service.triggerAdmin(admin, dataset, List.of("m3")))
        .isInstanceOfSatisfying(
            RunRefusedException.class, e -> assertThat(e.code()).isEqualTo("daily_budget"));
    assertThat(adapter.calls()).isEqualTo(6);
  }

  @Test
  void theOnDemandShareStillStopsAtDailyMinusReserveWhenNoNightlyRanFirst() {
    serve("m1", "m2", "m3", "m4", "m5");
    for (String m : List.of("m1", "m2", "m3", "m4")) {
      service.triggerAdmin(admin, dataset, List.of(m));
    }

    assertThatThrownBy(() -> service.triggerAdmin(admin, dataset, List.of("m5")))
        .isInstanceOfSatisfying(
            RunRefusedException.class, e -> assertThat(e.code()).isEqualTo("daily_budget"));
  }

  @Test
  void theBudgetsStartAgainOnTheNextUtcDay() {
    serve("m1", "m2", "m3");
    asCommissioner("m1");
    clock.advance(Duration.ofMinutes(20));
    asCommissioner("m2");
    clock.advance(Duration.ofMinutes(20));
    assertThatThrownBy(() -> asCommissioner("m3")).isInstanceOf(RunRefusedException.class);

    clock.freeze(
        Instant.parse("2031-01-01T00:00:00Z")
            .plus(
                Duration.ofDays(
                    Duration.between(Instant.parse("2031-01-01T00:00:00Z"), day).toDays() + 1))
            .plusSeconds(60));

    assertThat(asCommissioner("m3").outcome()).isEqualTo("ok");
  }

  @Test
  void everyRefusalIsARecordedRunThatNamesWhyAndHasNoProviderCalls() {
    serve("m1", "m2");
    asCommissioner("m1");
    clock.advance(Duration.ofMinutes(1));
    assertThatThrownBy(() -> asCommissioner("m2")).isInstanceOf(RunRefusedException.class);

    var refused =
        jdbc.queryForMap(
            "SELECT outcome, refusal, provider_calls, refused_count FROM ingest_runs"
                + " WHERE dataset_id = ? AND outcome = 'refused'",
            dataset);
    assertThat(refused)
        .containsEntry("refusal", "cooldown")
        .containsEntry("provider_calls", 0)
        .containsEntry("refused_count", 1);
  }
}
