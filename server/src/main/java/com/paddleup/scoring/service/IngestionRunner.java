package com.paddleup.scoring.service;

import com.paddleup.packs.dto.StatLineDto;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.packs.service.DataAdapter;
import com.paddleup.packs.service.PackService;
import com.paddleup.packs.service.SeasonDatasetService;
import com.paddleup.scoring.config.IngestionProperties;
import com.paddleup.scoring.model.IngestRun;
import com.paddleup.scoring.model.IngestRunMatch;
import com.paddleup.scoring.model.IngestRunMatch.Result;
import com.paddleup.scoring.model.MatchState;
import com.paddleup.scoring.repository.IngestRunRepository;
import com.paddleup.scoring.repository.IngestStateRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Executes one admitted run, the same way whoever triggered it: pick the matches, fetch each, apply
 * each in its own transaction, record each result, then end the run. Nothing here throws to the
 * caller: a provider or database error ends that match as failed, or the run as failed, and never
 * reaches an auction. Not transactional: each step commits on its own, so a run killed mid-way
 * keeps every match it finished and the next run completes the rest.
 */
@Service
class IngestionRunner {

  private static final Logger log = LoggerFactory.getLogger(IngestionRunner.class);

  /** What an admitted run is to do; {@code matchIds} null means every match that is due. */
  record RunRequest(UUID runId, UUID datasetId, IngestRun.Trigger trigger, List<String> matchIds) {}

  private final IngestRunRepository runs;
  private final IngestStateRepository states;
  private final FetchSource fetchSource;
  private final MatchApplier applier;
  private final SeasonDatasetService seasons;
  private final PackService packs;
  private final IngestionProperties props;
  private final Clock clock;

  IngestionRunner(
      IngestRunRepository runs,
      IngestStateRepository states,
      FetchSource fetchSource,
      MatchApplier applier,
      SeasonDatasetService seasons,
      PackService packs,
      IngestionProperties props,
      Clock clock) {
    this.runs = runs;
    this.states = states;
    this.fetchSource = fetchSource;
    this.applier = applier;
    this.seasons = seasons;
    this.packs = packs;
    this.props = props;
    this.clock = clock;
  }

  /**
   * The matches a run of this kind looks at, new ones first and then in play order. Nightly:
   * started and either never applied (a not-completed or failed one only until it has had {@code
   * nightly-attempts} looks) or applied within the refetch window. On demand without names: every
   * started match, whatever its attempts.
   */
  List<String> due(UUID datasetId, IngestRun.Trigger trigger) {
    Instant now = clock.instant();
    Instant since =
        trigger == IngestRun.Trigger.NIGHTLY
            ? now.minus(Duration.ofDays(props.refetchDays()))
            : Instant.EPOCH;
    int attempts =
        trigger == IngestRun.Trigger.NIGHTLY ? props.nightlyAttempts() : Integer.MAX_VALUE;
    return states.dueNightly(datasetId, now, since, attempts);
  }

  /**
   * The dataset's adapter, when its pack has one and it can make calls (its key is configured). An
   * unavailable adapter reads as no provider, so no call is budgeted and no attempt is counted.
   */
  Optional<DataAdapter> adapterOf(UUID datasetId) {
    return seasons.packId(datasetId).flatMap(this::adapterForPack).filter(DataAdapter::available);
  }

  private Optional<DataAdapter> adapterForPack(String packId) {
    try {
      return packs.adapterFor(packId);
    } catch (RuntimeException e) {
      return Optional.empty();
    }
  }

  void execute(RunRequest request) {
    UUID runId = request.runId();
    try {
      DataAdapter adapter = adapterOf(request.datasetId()).orElse(null);
      if (adapter == null) {
        runs.finish(runId, IngestRun.Outcome.FAILED, clock.instant(), List.of(), null);
        return;
      }
      List<String> matches =
          request.matchIds() != null
              ? request.matchIds()
              : due(request.datasetId(), request.trigger());
      List<String> notFetched = new ArrayList<>();
      AtomicBoolean quotaGone = new AtomicBoolean();
      int good = 0;
      int bad = 0;
      for (String matchId : matches) {
        if (quotaGone.get()) {
          notFetched.add(matchId);
          runs.insertMatch(runId, new IngestRunMatch(matchId, Result.NOT_FETCHED, 0, false));
          continue;
        }
        Result result = process(adapter, request, matchId, notFetched, quotaGone);
        switch (result) {
          case FAILED -> bad++;
          case NOT_FETCHED -> {}
          default -> good++;
        }
      }
      IngestRun.Outcome outcome;
      if (bad > 0 && good == 0) {
        outcome = IngestRun.Outcome.FAILED;
      } else if (bad > 0 || !notFetched.isEmpty()) {
        outcome = IngestRun.Outcome.PARTIAL;
      } else {
        outcome = IngestRun.Outcome.OK;
      }
      runs.finish(runId, outcome, clock.instant(), notFetched, null);
    } catch (RuntimeException e) {
      log.error("ingestion run {} failed: {}", runId, e.getClass().getSimpleName());
      try {
        runs.finish(runId, IngestRun.Outcome.FAILED, clock.instant(), List.of(), null);
      } catch (RuntimeException again) {
        log.error("ingestion run {} could not be ended", runId);
      }
    }
  }

  /**
   * Fetches and applies one match. When the provider says its daily quota is gone the match is
   * recorded as not fetched, with no state written (so no nightly attempt is used), and {@code
   * quotaGone} is set so the run makes no more calls.
   */
  private Result process(
      DataAdapter adapter,
      RunRequest request,
      String matchId,
      List<String> notFetched,
      AtomicBoolean quotaGone) {
    UUID datasetId = request.datasetId();
    UUID runId = request.runId();
    FetchSource.Outcome fetched = fetchSource.fetch(adapter, runId, matchId);
    switch (fetched.kind()) {
      case REFUSED -> {
        notFetched.add(matchId);
        runs.insertMatch(runId, new IngestRunMatch(matchId, Result.NOT_FETCHED, 0, false));
        return Result.NOT_FETCHED;
      }
      case QUOTA_EXHAUSTED -> {
        quotaGone.set(true);
        notFetched.add(matchId);
        runs.insertMatch(runId, new IngestRunMatch(matchId, Result.NOT_FETCHED, 0, false));
        return Result.NOT_FETCHED;
      }
      case FAILED -> {
        return failed(datasetId, matchId, runId, request.trigger());
      }
      default -> {
        StatSheetDto sheet = fetched.sheet();
        if (!sheet.completed()) {
          if (!isApplied(datasetId, matchId)) {
            states.upsert(
                datasetId,
                matchId,
                MatchState.Status.NOT_COMPLETED,
                null,
                runId,
                request.trigger() == IngestRun.Trigger.NIGHTLY);
          }
          runs.insertMatch(
              runId, new IngestRunMatch(matchId, Result.NOT_COMPLETED, 0, fetched.reused()));
          return Result.NOT_COMPLETED;
        }
        try {
          MatchApplier.Applied applied =
              applier.apply(datasetId, matchId, canonical(adapter, sheet), runId);
          runs.insertMatch(
              runId,
              new IngestRunMatch(matchId, applied.result(), applied.held(), fetched.reused()));
          return applied.result();
        } catch (RuntimeException e) {
          log.warn("match {} could not be applied: {}", matchId, e.getClass().getSimpleName());
          return failed(datasetId, matchId, runId, request.trigger());
        }
      }
    }
  }

  private Result failed(UUID datasetId, String matchId, UUID runId, IngestRun.Trigger trigger) {
    if (!isApplied(datasetId, matchId)) {
      states.upsert(
          datasetId,
          matchId,
          MatchState.Status.FAILED,
          null,
          runId,
          trigger == IngestRun.Trigger.NIGHTLY);
    }
    runs.insertMatch(runId, new IngestRunMatch(matchId, Result.FAILED, 0, false));
    return Result.FAILED;
  }

  /**
   * A match already applied stays applied when a later look fails or finds it not completed: its
   * stored values stand, and the refetch window still decides when it is looked at again. The
   * failure is only on the run's own record.
   */
  private boolean isApplied(UUID datasetId, String matchId) {
    return states
        .find(datasetId, matchId)
        .map(s -> s.status() == MatchState.Status.APPLIED)
        .orElse(false);
  }

  /** The sheet with each external player id replaced by the provider's canonical one. */
  private static StatSheetDto canonical(DataAdapter adapter, StatSheetDto sheet) {
    List<StatLineDto> lines = new ArrayList<>();
    for (StatLineDto line : sheet.lines()) {
      String id = adapter.mapPlayerId(line.playerId()).orElse(line.playerId());
      lines.add(new StatLineDto(id, line.stats(), line.events()));
    }
    return new StatSheetDto(sheet.externalMatchId(), lines, sheet.completed(), sheet.completedAt());
  }
}
