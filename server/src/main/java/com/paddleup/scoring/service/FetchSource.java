package com.paddleup.scoring.service;

import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.packs.exception.AdapterCallException;
import com.paddleup.packs.service.DataAdapter;
import com.paddleup.scoring.config.IngestionProperties;
import com.paddleup.scoring.model.FetchedSheet;
import com.paddleup.scoring.repository.IngestFetchRepository;
import com.paddleup.scoring.repository.IngestRunRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Gets a match's sheet for a run. A sheet fetched for the same (adapter key, external match id)
 * within {@code fetch-reuse} is reused at no provider call and no budget, whichever dataset or room
 * asked first. Otherwise one provider call is made per attempt: each is paid from the budget first,
 * a transient error is retried with backoff up to the configured limit, and a permanent one stops
 * at once. A provider that says its daily quota is gone is not retried either: the outcome is
 * {@link Kind#QUOTA_EXHAUSTED}, so the run can stop spending calls. Every successful call is saved
 * for reuse. Provider errors never leave this class as anything but {@link Outcome#FAILED}: they
 * cannot reach an auction.
 */
@Service
class FetchSource {

  private static final Logger log = LoggerFactory.getLogger(FetchSource.class);

  /** How the fetch ended. */
  enum Kind {
    FETCHED,
    REUSED,
    REFUSED,
    QUOTA_EXHAUSTED,
    FAILED
  }

  /** The sheet for FETCHED and REUSED; the refusal code for REFUSED. */
  record Outcome(Kind kind, StatSheetDto sheet, String refusal) {
    boolean reused() {
      return kind == Kind.REUSED;
    }
  }

  private final IngestFetchRepository fetches;
  private final IngestRunRepository runs;
  private final IngestionBudget budget;
  private final IngestionProperties props;
  private final Sleeper sleeper;
  private final Clock clock;

  FetchSource(
      IngestFetchRepository fetches,
      IngestRunRepository runs,
      IngestionBudget budget,
      IngestionProperties props,
      Sleeper sleeper,
      Clock clock) {
    this.fetches = fetches;
    this.runs = runs;
    this.budget = budget;
    this.props = props;
    this.sleeper = sleeper;
    this.clock = clock;
  }

  Outcome fetch(DataAdapter adapter, UUID runId, String matchId) {
    Optional<FetchedSheet> cached =
        props.fetchReuse().isZero() ? Optional.empty() : fetches.find(adapter.key(), matchId);
    Instant now = clock.instant();
    if (cached.isPresent() && fresh(cached.get(), now)) {
      runs.addReusedFetch(runId);
      return new Outcome(Kind.REUSED, cached.get().sheet(), null);
    }
    int attempts = props.retries() + 1;
    for (int attempt = 1; attempt <= attempts; attempt++) {
      Optional<String> refusal = budget.spendCall(runId);
      if (refusal.isPresent()) {
        return new Outcome(Kind.REFUSED, null, refusal.get());
      }
      try {
        StatSheetDto sheet = adapter.fetchStats(matchId);
        save(adapter, matchId, sheet, runId);
        return new Outcome(Kind.FETCHED, sheet, null);
      } catch (AdapterCallException e) {
        log.warn(
            "provider call failed for match {} (attempt {}): {}", matchId, attempt, e.getMessage());
        if (e.quotaExhausted()) {
          return new Outcome(Kind.QUOTA_EXHAUSTED, null, null);
        }
        if (!e.retryable() || attempt == attempts) {
          return new Outcome(Kind.FAILED, null, null);
        }
        if (!pause(props.backoffFor(attempt))) {
          return new Outcome(Kind.FAILED, null, null);
        }
      } catch (RuntimeException e) {
        log.warn("adapter error for match {}: {}", matchId, e.getClass().getSimpleName());
        return new Outcome(Kind.FAILED, null, null);
      }
    }
    return new Outcome(Kind.FAILED, null, null);
  }

  /**
   * Saves the sheet for reuse. It is only a cache: a failure here must not fail a fetch already
   * paid for, so it is logged (the exception type only: never the key or the provider's body) and
   * the fetched sheet is used as it is.
   */
  private void save(DataAdapter adapter, String matchId, StatSheetDto sheet, UUID runId) {
    try {
      fetches.upsert(adapter.key(), matchId, sheet, clock.instant(), runId);
    } catch (RuntimeException e) {
      log.warn(
          "fetch reuse cache not written for match {}: {}", matchId, e.getClass().getSimpleName());
    }
  }

  /** Younger than the reuse window, and not stamped in the future (a skewed clock). */
  private boolean fresh(FetchedSheet cached, Instant now) {
    return !cached.fetchedAt().isAfter(now)
        && cached.fetchedAt().plus(props.fetchReuse()).isAfter(now);
  }

  private boolean pause(java.time.Duration wait) {
    try {
      sleeper.sleep(wait);
      return true;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }
}
