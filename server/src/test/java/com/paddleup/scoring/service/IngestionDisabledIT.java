package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.packs.dto.StatSheetDto;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.NoSuchBeanDefinitionException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;

/**
 * Ingestion is off by default (paddleup.ingestion.enabled=false): no nightly job, and every trigger
 * is refused before any run row, budget or provider call. Reads stay open.
 */
@TestPropertySource(properties = "paddleup.ingestion.enabled=false")
class IngestionDisabledIT extends AbstractIngestionIT {

  @Autowired IngestionService ingestion;
  @Autowired ApplicationContext context;

  private UUID dataset;
  private Person commissioner;
  private UUID room;
  private int callsBefore;

  private void setUpRoom() {
    dataset = newDataset();
    commissioner = person();
    room = roomOn(commissioner);
    match(dataset, "m1");
    callsBefore = count("SELECT count(*) FROM ingest_calls");
    adapter.knowPlayer("x-1", "pv-1");
    adapter.serve("m1", new StatSheetDto("m1", List.of(line("x-1", "2", "6")), true, day));
  }

  private void assertNothingHappened() {
    assertThat(count("SELECT count(*) FROM ingest_runs WHERE dataset_id = ?", dataset)).isZero();
    assertThat(count("SELECT count(*) FROM ingest_calls")).isEqualTo(callsBefore);
    assertThat(adapter.calls()).isZero();
  }

  @Test
  void theDefaultIsOff() {
    assertThat(context.getBean(com.paddleup.scoring.config.IngestionProperties.class).enabled())
        .isFalse();
  }

  @Test
  void theRoomTriggerIs409IngestionDisabledWithNoRunRowAndNoProviderCall() {
    setUpRoom();

    var response =
        post(commissioner, "/api/rooms/" + room + "/ingestion/runs", Map.of("matchId", "m1"));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(body(response).get("error").asText()).isEqualTo("ingestion_disabled");
    assertNothingHappened();
  }

  @Test
  void theAdminTriggerIs409IngestionDisabledWithNoRunRowAndNoProviderCall() {
    setUpRoom();
    Person admin = new Person(ADMIN_EMAIL, signIn(ADMIN_EMAIL));

    var response =
        post(admin, "/api/admin/ingestion/runs", Map.of("datasetId", dataset.toString()));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(body(response).get("error").asText()).isEqualTo("ingestion_disabled");
    assertNothingHappened();
  }

  @Test
  void authorisationIsStillCheckedFirst() {
    setUpRoom();
    String runs = "/api/rooms/" + room + "/ingestion/runs";
    Person outsider = person();
    String code = issueInvite(commissioner, room.toString());
    Person member = joinNew(room.toString(), code, "crimson");

    assertThat(post(null, runs, Map.of("matchId", "m1")).getStatusCode())
        .isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(post(outsider, runs, Map.of("matchId", "m1")).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(post(member, runs, Map.of("matchId", "m1")).getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(
            post(commissioner, "/api/admin/ingestion/runs", Map.of("datasetId", dataset.toString()))
                .getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertNothingHappened();
  }

  @Test
  void theReadOnlyAndAlertRoutesStillWorkForAnAdmin() {
    setUpRoom();
    Person admin = new Person(ADMIN_EMAIL, signIn(ADMIN_EMAIL));

    assertThat(get(admin, "/api/admin/ingestion/runs").getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(get(admin, "/api/admin/ingestion/alerts").getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(
            post(admin, "/api/admin/ingestion/alerts/" + UUID.randomUUID() + "/dismiss", null)
                .getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
  }

  @Test
  void theNightlyJobIsNotScheduledAndNeverStartsARun() {
    setUpRoom();

    assertThat(context.getBeanNamesForType(NightlyIngestionJob.class)).isEmpty();
    assertThat(ingestion.triggerNightly()).isEmpty();
    assertThat(ingestion.triggerNightly(dataset)).isEmpty();
    assertNothingHappened();
  }

  @Test
  void noBeanOfTheNightlyJobExists() {
    org.junit.jupiter.api.Assertions.assertThrows(
        NoSuchBeanDefinitionException.class, () -> context.getBean(NightlyIngestionJob.class));
  }
}
