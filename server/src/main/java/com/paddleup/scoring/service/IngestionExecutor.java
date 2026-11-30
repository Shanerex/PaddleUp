package com.paddleup.scoring.service;

import com.paddleup.scoring.config.IngestionProperties;
import jakarta.annotation.PreDestroy;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.springframework.stereotype.Component;

/**
 * Runs ingestion off the request thread, one run at a time. Provider work is slow and bursty and
 * must never share a thread with the auction. With {@code paddleup.ingestion.sync=true} (tests)
 * work runs on the calling thread instead.
 */
@Component
class IngestionExecutor {

  private final ExecutorService pool;

  IngestionExecutor(IngestionProperties props) {
    this.pool =
        props.sync()
            ? null
            : Executors.newSingleThreadExecutor(
                task -> {
                  Thread thread = new Thread(task, "ingestion");
                  thread.setDaemon(true);
                  return thread;
                });
  }

  void submit(Runnable work) {
    if (pool == null) {
      work.run();
    } else {
      pool.execute(work);
    }
  }

  @PreDestroy
  void shutdown() {
    if (pool != null) {
      pool.shutdownNow();
    }
  }
}
