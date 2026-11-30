package com.paddleup.scoring.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.rooms.AbstractRoomsIT;
import com.paddleup.rooms.service.ScoringRoomPort;
import com.paddleup.scoring.service.MatchStatsService;
import com.paddleup.support.StubFootballAdapter;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.TestPropertySource;

/**
 * AC-5, AC-6, AC-7, AC-9, AC-13, AC-15: the ingestion routes over real HTTP. The adapter is
 * scripted, runs execute on the calling thread, and each test uses its own UTC day.
 */
@TestPropertySource(
    properties = {
      "paddleup.packs.dir=src/test/resources/packs-adapter/with-key",
      "paddleup.admin.emails=ingest-api-admin@example.test",
      "paddleup.ingestion.enabled=true",
      "paddleup.ingestion.nightly-cron=-",
      "paddleup.ingestion.sync=true"
    })
@Import(IngestionApiIT.Stubs.class)
class IngestionApiIT extends AbstractRoomsIT {

  static final String ADMIN = "ingest-api-admin@example.test";
  private static final AtomicInteger DAYS = new AtomicInteger(500);

  @TestConfiguration
  static class Stubs {
    @Bean
    StubFootballAdapter stubFootballAdapter() {
      return new StubFootballAdapter();
    }
  }

  @Autowired StubFootballAdapter adapter;
  @Autowired MatchStatsService matchStats;
  @Autowired ScoringRoomPort port;

  UUID dataset;
  UUID room;
  Person commissioner;
  Person admin;
  Instant day;

  @BeforeEach
  void setUp() {
    adapter.reset();
    importSeason(
        "stub-football",
        """
        name,country,role,tags,base_price,set,provider_id
        Ana Gil,Spain,gk,local,500000,Keepers,pv-1
        Bo Dan,Brazil,def,foreign,1000000,Defence,pv-2
        """);
    day = Instant.parse("2032-01-01T12:00:00Z").plus(Duration.ofDays(DAYS.getAndIncrement()));
    clock.freeze(day);
    commissioner = person();
    admin = new Person(ADMIN, signIn(ADMIN));
    room = UUID.fromString(createRoom(commissioner, "stub-football", "standard"));
    dataset = port.ruleInputs(room).datasetId();
    matchStats.upsertMatch(dataset, "m1", day.minus(Duration.ofDays(1)));
    adapter.knowPlayer("x-1", "pv-1");
    adapter.serve(
        "m1",
        new StatSheetDto(
            "m1",
            List.of(
                new com.paddleup.packs.dto.StatLineDto(
                    "x-1", Map.of("assists", new java.math.BigDecimal("2")), Map.of()),
                new com.paddleup.packs.dto.StatLineDto(
                    "ghost", Map.of("assists", java.math.BigDecimal.ONE), Map.of())),
            true,
            day.minus(Duration.ofHours(3))));
  }

  private String runs(UUID roomId) {
    return "/api/rooms/" + roomId + "/ingestion/runs";
  }

  @Test
  void aSignedOutCallerGets401AndANonMemberGets404AndAMemberWhoIsNotTheCommissionerGets403() {
    String code = issueInvite(commissioner, room.toString());
    Person member = joinNew(room.toString(), code, "crimson");
    Person outsider = person();

    assertThat(post(null, runs(room), Map.of("matchId", "m1")).getStatusCode())
        .isEqualTo(HttpStatus.UNAUTHORIZED);
    assertThat(post(outsider, runs(room), Map.of("matchId", "m1")).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(post(member, runs(room), Map.of("matchId", "m1")).getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(adapter.calls()).isZero();
  }

  @Test
  void aCommissionerRunAppliesTheMatchToEveryRoomOnTheDataset() {
    Person otherCommissioner = person();
    UUID otherRoom = UUID.fromString(createRoom(otherCommissioner, "stub-football", "standard"));

    var response = post(commissioner, runs(room), Map.of("matchId", "m1"));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
    JsonNode run = body(response);
    assertThat(run.get("outcome").asText()).isEqualTo("ok");
    assertThat(run.get("applied").asInt()).isEqualTo(1);
    assertThat(run.get("held").asInt()).isEqualTo(1);
    for (UUID r : List.of(room, otherRoom)) {
      assertThat(
              jdbc.queryForObject(
                  "SELECT count(*) FROM scoring_points WHERE room_id = ? AND match_id = 'm1'",
                  Integer.class,
                  r))
          .isEqualTo(1);
    }
  }

  @Test
  void aMatchOutsideTheRoomsDatasetIsRefusedAndNotFetched() {
    var response = post(commissioner, runs(room), Map.of("matchId", "not-mine"));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(body(response).get("error").asText()).isEqualTo("unknown_match");
    assertThat(adapter.calls()).isZero();
  }

  @Test
  void aBodyWithoutAMatchIdIs400() {
    assertThat(post(commissioner, runs(room), Map.of("other", "x")).getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
  }

  @Test
  void aSecondRunInsideTheCooldownIs429WithTheRetryTimeAndMakesNoProviderCall() {
    var first = body(post(commissioner, runs(room), Map.of("matchId", "m1")));
    int calls = adapter.calls();
    clock.advance(Duration.ofMinutes(2));

    var second = post(commissioner, runs(room), Map.of("matchId", "m1"));

    assertThat(second.getStatusCode()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
    JsonNode refusal = body(second);
    assertThat(refusal.get("error").asText()).isEqualTo("cooldown");
    assertThat(Instant.parse(refusal.get("retryAt").asText()))
        .isEqualTo(Instant.parse(first.get("startedAt").asText()).plus(Duration.ofMinutes(15)));
    assertThat(refusal.get("runId").asText()).isNotBlank();
    assertThat(adapter.calls()).isEqualTo(calls);
  }

  @Test
  void aTriggerWhileARunIsActiveIs409NamingTheActiveRun() {
    UUID active = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO ingest_runs (id, dataset_id, trigger_kind, started_at, outcome)"
            + " VALUES (?, ?, 'nightly', ?, 'running')",
        active,
        dataset,
        java.sql.Timestamp.from(day));

    var response = post(commissioner, runs(room), Map.of("matchId", "m1"));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.CONFLICT);
    assertThat(body(response).get("error").asText()).isEqualTo("run_active");
    assertThat(body(response).get("runId").asText()).isEqualTo(active.toString());
    assertThat(adapter.calls()).isZero();
    jdbc.update("UPDATE ingest_runs SET outcome = 'interrupted' WHERE id = ?", active);
  }

  @Test
  void anAppAdminMayTriggerAnyRoomsMatchThroughTheRoomRoute() {
    var response = post(admin, runs(room), Map.of("matchId", "m1"));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
    assertThat(body(response).get("roomId").isNull()).isTrue();
  }

  // ---- admin routes ----

  private static final String ADMIN_RUNS = "/api/admin/ingestion/runs";

  @Test
  void everyAdminRouteIs403ForANonAdminAndARoomMemberCannotReadRuns() {
    UUID anyId = UUID.randomUUID();
    assertThat(get(commissioner, ADMIN_RUNS).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(get(commissioner, ADMIN_RUNS + "/" + anyId).getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(get(commissioner, "/api/admin/ingestion/alerts").getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(post(commissioner, ADMIN_RUNS, Map.of("datasetId", dataset)).getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(
            post(commissioner, "/api/admin/ingestion/alerts/" + anyId + "/dismiss", null)
                .getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(
            post(
                    commissioner,
                    "/api/admin/ingestion/alerts/" + anyId + "/map",
                    Map.of("seasonPlayerId", anyId))
                .getStatusCode())
        .isEqualTo(HttpStatus.FORBIDDEN);
    assertThat(get(null, ADMIN_RUNS).getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
  }

  @Test
  void anAdminTriggersReadsRunsAndResolvesAnAlert() {
    var triggered =
        post(admin, ADMIN_RUNS, Map.of("datasetId", dataset, "matchIds", List.of("m1")));
    assertThat(triggered.getStatusCode()).isEqualTo(HttpStatus.ACCEPTED);
    String runId = body(triggered).get("id").asText();

    JsonNode detail = body(get(admin, ADMIN_RUNS + "/" + runId));
    assertThat(detail.get("matches")).hasSize(1);
    assertThat(detail.get("matches").get(0).get("result").asText()).isEqualTo("applied");
    assertThat(body(get(admin, ADMIN_RUNS)).findValuesAsText("id")).contains(runId);
    assertThat(get(admin, ADMIN_RUNS + "/" + UUID.randomUUID()).getStatusCode())
        .isEqualTo(HttpStatus.NOT_FOUND);

    JsonNode alerts = body(get(admin, "/api/admin/ingestion/alerts?status=open"));
    JsonNode alert = null;
    for (JsonNode a : alerts) {
      if (a.get("datasetId").asText().equals(dataset.toString())) {
        alert = a;
      }
    }
    assertThat(alert).isNotNull();
    assertThat(alert.get("providerPlayerId").asText()).isEqualTo("ghost");

    UUID target =
        jdbc.queryForObject(
            "SELECT id FROM season_players WHERE dataset_id = ? AND provider_player_id = 'pv-2'",
            UUID.class,
            dataset);
    var mapped =
        post(
            admin,
            "/api/admin/ingestion/alerts/" + alert.get("id").asText() + "/map",
            Map.of("seasonPlayerId", target));
    assertThat(mapped.getStatusCode()).isEqualTo(HttpStatus.OK);
    assertThat(body(mapped).get("status").asText()).isEqualTo("mapped");
    assertThat(
            post(
                    admin,
                    "/api/admin/ingestion/alerts/" + alert.get("id").asText() + "/dismiss",
                    null)
                .getStatusCode())
        .isEqualTo(HttpStatus.CONFLICT);
    assertThat(get(admin, "/api/admin/ingestion/alerts?status=nope").getStatusCode())
        .isEqualTo(HttpStatus.BAD_REQUEST);
  }

  @Test
  void anAdminTriggerForAnUnknownMatchIs404WithNoRun() {
    var response =
        post(admin, ADMIN_RUNS, Map.of("datasetId", dataset, "matchIds", List.of("zzz")));

    assertThat(response.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND);
    assertThat(adapter.calls()).isZero();
  }
}
