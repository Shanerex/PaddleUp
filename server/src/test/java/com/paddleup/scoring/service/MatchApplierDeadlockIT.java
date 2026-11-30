package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.scoring.repository.IngestStateRepository;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionTemplate;

/** CR-1: mapping a player held in several matches must not deadlock with a run applying one. */
class MatchApplierDeadlockIT extends AbstractIngestionIT {

  @Autowired MatchApplier applier;
  @Autowired IngestStateRepository states;
  @Autowired TransactionTemplate tx;

  private UUID aRun(UUID dataset) {
    UUID run = UUID.randomUUID();
    jdbc.update(
        "INSERT INTO ingest_runs (id, dataset_id, trigger_kind, started_at, outcome)"
            + " VALUES (?, ?, 'nightly', now(), 'interrupted')",
        run,
        dataset);
    return run;
  }

  private int waitingOnAnAdvisoryLock() {
    return count("SELECT count(*) FROM pg_locks WHERE locktype = 'advisory' AND NOT granted");
  }

  @Test
  void mappingAPlayerHeldInTwoMatchesWaitsForARunsMatchLockWithoutDeadlock() throws Exception {
    UUID dataset = newDataset();
    UUID room = roomOn(person());
    match(dataset, "m1");
    match(dataset, "m2");
    for (String m : new String[] {"m1", "m2"}) {
      applier.apply(
          dataset, m, sheet(m, line("pv-1", "1", "0"), line("zz-9", "5", "0")), aRun(dataset));
    }
    UUID target = seasonPlayer(dataset, "pv-2");
    var holdingMatch = new CountDownLatch(1);
    ExecutorService pool = Executors.newFixedThreadPool(2);
    try {
      // A run applying m2: it holds m2's lock, then needs the room's rule row to recompute.
      Future<?> run =
          pool.submit(
              () ->
                  tx.executeWithoutResult(
                      s -> {
                        states.lockMatch(dataset, "m2");
                        holdingMatch.countDown();
                        long end = System.currentTimeMillis() + 15_000;
                        while (waitingOnAnAdvisoryLock() == 0 && System.currentTimeMillis() < end) {
                          sleep(50);
                        }
                        sleep(300);
                        scoring.recompute(room, "m2");
                      }));
      assertThat(holdingMatch.await(10, TimeUnit.SECONDS)).isTrue();
      Future<Integer> mapping = pool.submit(() -> applier.applyMapped(dataset, "zz-9", target));

      run.get(30, TimeUnit.SECONDS);
      assertThat(mapping.get(30, TimeUnit.SECONDS)).isEqualTo(2);
    } finally {
      pool.shutdownNow();
    }
    assertThat(count("SELECT count(*) FROM ingest_held_rows WHERE dataset_id = ?", dataset))
        .isZero();
  }

  private static void sleep(long millis) {
    try {
      Thread.sleep(millis);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
