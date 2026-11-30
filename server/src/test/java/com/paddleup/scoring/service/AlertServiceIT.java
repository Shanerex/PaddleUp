package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.scoring.dto.IngestionAlertDto;
import com.paddleup.scoring.exception.AlertRefusedException;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

/** AC-13: an unmappable player is never dropped, and an admin resolves it. */
class AlertServiceIT extends AbstractIngestionIT {

  @Autowired IngestionService service;
  @Autowired AlertService alertService;
  @Autowired org.springframework.transaction.PlatformTransactionManager transactions;

  UUID dataset;
  UUID room;
  UserId admin;

  @BeforeEach
  void setUp() {
    dataset = newDataset();
    room = roomOn(person());
    admin = new UserId(userId(new Person(ADMIN_EMAIL, signIn(ADMIN_EMAIL))));
    adapter.knowPlayer("x-1", "pv-1");
    match(dataset, "m1");
    adapter.serve(
        "m1",
        new StatSheetDto(
            "m1",
            List.of(line("x-1", "2", "6"), line("ghost", "4", "0")),
            true,
            day.minus(Duration.ofDays(1))));
  }

  private IngestionAlertDto theAlert() {
    return alertService.list("open").stream()
        .filter(a -> a.datasetId().equals(dataset))
        .findFirst()
        .orElseThrow();
  }

  private void runAgain() {
    clock.advance(Duration.ofMinutes(20));
    service.triggerAdmin(admin, dataset, List.of("m1"));
  }

  @Test
  void oneAlertExistsAfterThreeMoreRunsAndTheRowStaysUnscored() {
    runAgain();
    runAgain();
    runAgain();
    runAgain();

    assertThat(count("SELECT count(*) FROM ingest_alerts WHERE dataset_id = ?", dataset))
        .isEqualTo(1);
    assertThat(theAlert().kind()).isEqualTo("unmapped");
    assertThat(theAlert().providerPlayerId()).isEqualTo("ghost");
    assertThat(pointRows(room, "m1")).hasSize(1);
  }

  @Test
  void mappingAppliesTheHeldRowChangesThatPlayersPointsOnceAndResolvesTheAlert() {
    runAgain();
    UUID target = seasonPlayer(dataset, "pv-3");
    List<String> before = pointRows(room, "m1");

    var mapped = alertService.map(admin, theAlert().id(), target);

    assertThat(mapped.status()).isEqualTo("mapped");
    List<String> after = pointRows(room, "m1");
    assertThat(after).hasSize(2);
    assertThat(after).containsAll(before);
    assertThat(count("SELECT count(*) FROM ingest_held_rows WHERE dataset_id = ?", dataset))
        .isZero();
    assertThat(alertService.list("open").stream().filter(a -> a.datasetId().equals(dataset)))
        .isEmpty();

    runAgain();
    assertThat(pointRows(room, "m1")).isEqualTo(after);
    assertThat(count("SELECT count(*) FROM ingest_alerts WHERE dataset_id = ?", dataset))
        .isEqualTo(1);
  }

  @Test
  void dismissingKeepsTheRowUnscoredAndNoSecondAlertAppears() {
    runAgain();
    var dismissed = alertService.dismiss(admin, theAlertIdAnyStatus());

    assertThat(dismissed.status()).isEqualTo("dismissed");
    runAgain();
    runAgain();
    assertThat(pointRows(room, "m1")).hasSize(1);
    assertThat(count("SELECT count(*) FROM ingest_held_rows WHERE dataset_id = ?", dataset))
        .isEqualTo(1);
    assertThat(count("SELECT count(*) FROM ingest_alerts WHERE dataset_id = ?", dataset))
        .isEqualTo(1);
  }

  private UUID theAlertIdAnyStatus() {
    return jdbc.queryForObject(
        "SELECT id FROM ingest_alerts WHERE dataset_id = ?", UUID.class, dataset);
  }

  @Test
  void aResolvedAlertAndABadPlayerAreRefused() {
    runAgain();
    UUID id = theAlert().id();
    UUID foreign = seasonPlayer(newDataset(), "pv-1");

    assertThatThrownBy(() -> alertService.map(admin, id, foreign))
        .isInstanceOfSatisfying(
            AlertRefusedException.class, e -> assertThat(e.code()).isEqualTo("unknown_player"));
    alertService.dismiss(admin, id);
    assertThatThrownBy(() -> alertService.dismiss(admin, id))
        .isInstanceOfSatisfying(
            AlertRefusedException.class, e -> assertThat(e.code()).isEqualTo("alert_resolved"));
    assertThatThrownBy(() -> alertService.map(admin, id, seasonPlayer(dataset, "pv-3")))
        .isInstanceOfSatisfying(
            AlertRefusedException.class, e -> assertThat(e.code()).isEqualTo("alert_resolved"));
    assertThatThrownBy(
            () -> alertService.map(admin, UUID.randomUUID(), seasonPlayer(dataset, "pv-3")))
        .isInstanceOfSatisfying(
            AlertRefusedException.class, e -> assertThat(e.code()).isEqualTo("unknown_alert"));
  }

  @Test
  void anInvalidRowAlertCannotBeMappedButCanBeDismissed() {
    adapter.serve(
        "m1",
        new StatSheetDto(
            "m1",
            List.of(
                new com.paddleup.packs.dto.StatLineDto(
                    "x-1",
                    java.util.Map.of("assists", new java.math.BigDecimal("-3")),
                    java.util.Map.of())),
            true,
            day.minus(Duration.ofDays(1))));
    runAgain();
    var alert =
        alertService.list("open").stream()
            .filter(a -> a.datasetId().equals(dataset))
            .findFirst()
            .orElseThrow();

    assertThat(alert.kind()).isEqualTo("invalid_row");
    assertThat(alert.reason()).contains("below_min").contains("assists");
    assertThatThrownBy(() -> alertService.map(admin, alert.id(), seasonPlayer(dataset, "pv-3")))
        .isInstanceOfSatisfying(
            AlertRefusedException.class, e -> assertThat(e.code()).isEqualTo("not_mappable"));
    assertThat(alertService.dismiss(admin, alert.id()).status()).isEqualTo("dismissed");
  }

  /** CR-23: map locks the alert row first, so a second map of it waits and then is refused. */
  @Test
  void aMapWaitsForTheAlertRowLockBeforeItChecksTheAlertIsOpen() throws Exception {
    runAgain();
    UUID id = theAlert().id();
    UUID target = seasonPlayer(dataset, "pv-3");
    var executor = java.util.concurrent.Executors.newSingleThreadExecutor();
    try {
      new org.springframework.transaction.support.TransactionTemplate(transactions)
          .executeWithoutResult(
              tx -> {
                jdbc.queryForObject(
                    "SELECT id FROM ingest_alerts WHERE id = ? FOR UPDATE", UUID.class, id);
                var future = executor.submit(() -> alertService.map(admin, id, target));
                try {
                  Thread.sleep(700);
                } catch (InterruptedException e) {
                  throw new IllegalStateException(e);
                }
                assertThat(future.isDone()).as("map ran past a locked alert row").isFalse();
                jdbc.update(
                    "UPDATE ingest_alerts SET status = 'dismissed', resolved_by = NULL,"
                        + " resolved_at = now() WHERE id = ?",
                    id);
                lockedFuture = future;
              });
      assertThatThrownBy(() -> lockedFuture.get(10, java.util.concurrent.TimeUnit.SECONDS))
          .hasCauseInstanceOf(AlertRefusedException.class);
      assertThat(count("SELECT count(*) FROM ingest_player_maps WHERE dataset_id = ?", dataset))
          .isZero();
    } finally {
      executor.shutdownNow();
    }
  }

  java.util.concurrent.Future<?> lockedFuture;

  @Test
  void twoConcurrentMapsOfOneAlertCreditExactlyOnePlayerAndRefuseTheOther() throws Exception {
    runAgain();
    UUID id = theAlert().id();
    UUID first = seasonPlayer(dataset, "pv-3");
    UUID second = seasonPlayer(dataset, "pv-4");
    var executor = java.util.concurrent.Executors.newFixedThreadPool(2);
    var start = new java.util.concurrent.CountDownLatch(1);
    try {
      var a =
          executor.submit(
              () -> {
                start.await();
                return alertService.map(admin, id, first);
              });
      var b =
          executor.submit(
              () -> {
                start.await();
                return alertService.map(admin, id, second);
              });
      start.countDown();
      int refused = 0;
      for (var f : List.of(a, b)) {
        try {
          f.get(20, java.util.concurrent.TimeUnit.SECONDS);
        } catch (java.util.concurrent.ExecutionException e) {
          assertThat(e.getCause()).isInstanceOf(AlertRefusedException.class);
          refused++;
        }
      }
      assertThat(refused).isEqualTo(1);
    } finally {
      executor.shutdownNow();
    }

    UUID mapped =
        jdbc.queryForObject(
            "SELECT season_player_id FROM ingest_player_maps WHERE dataset_id = ?",
            UUID.class,
            dataset);
    assertThat(mapped).isIn(first, second);
    assertThat(
            jdbc.queryForList(
                "SELECT DISTINCT season_player_id FROM scoring_stat_values WHERE dataset_id = ?",
                UUID.class,
                dataset))
        .containsExactlyInAnyOrder(seasonPlayer(dataset, "pv-1"), mapped);
  }
}
