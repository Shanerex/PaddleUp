package com.paddleup.scoring.service;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.accounts.service.AdminAllowList;
import com.paddleup.rooms.dto.ScoringInputsDto;
import com.paddleup.rooms.exception.RoomForbiddenException;
import com.paddleup.rooms.service.ScoringRoomPort;
import com.paddleup.scoring.config.IngestionProperties;
import com.paddleup.scoring.dto.IngestionRunDto;
import com.paddleup.scoring.dto.RunMatchResultDto;
import com.paddleup.scoring.exception.InvalidRequestException;
import com.paddleup.scoring.exception.MatchRefusedException;
import com.paddleup.scoring.exception.RunRefusedException;
import com.paddleup.scoring.model.IngestRun;
import com.paddleup.scoring.model.IngestRunMatch;
import com.paddleup.scoring.repository.IngestRunRepository;
import com.paddleup.scoring.repository.IngestStateRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Starts ingestion runs: the nightly job, a Commissioner for a match of their room's dataset, or an
 * app admin for any dataset. Every trigger leaves a record, including one that is refused: the
 * dataset already has a running run (409 naming it), the pack has no provider (409), or the room is
 * in cooldown or a daily budget is spent (429 with the retry time). An admitted run is handed to
 * the single-thread executor and goes through the same {@link IngestionRunner} whoever started it.
 * Runs found still running at boot were cut off by a restart and become interrupted.
 */
@Service
public class IngestionService {

  private static final Logger log = LoggerFactory.getLogger(IngestionService.class);
  private static final int RUNS_LIST_MAX = 100;

  /** The outcome of the admission transaction. */
  private record Admission(UUID runId, String refusal, UUID activeRun, Instant retryAt) {
    boolean refused() {
      return refusal != null;
    }
  }

  private final IngestRunRepository runs;
  private final IngestStateRepository states;
  private final IngestionBudget budget;
  private final IngestionRunner runner;
  private final IngestionExecutor executor;
  private final ScoringRoomPort roomPort;
  private final AdminAllowList admins;
  private final TransactionTemplate tx;
  private final Clock clock;
  private final IngestionProperties props;

  IngestionService(
      IngestRunRepository runs,
      IngestStateRepository states,
      IngestionBudget budget,
      IngestionRunner runner,
      IngestionExecutor executor,
      ScoringRoomPort roomPort,
      AdminAllowList admins,
      PlatformTransactionManager transactions,
      Clock clock,
      IngestionProperties props) {
    this.props = props;
    this.runs = runs;
    this.states = states;
    this.budget = budget;
    this.runner = runner;
    this.executor = executor;
    this.roomPort = roomPort;
    this.admins = admins;
    this.tx = new TransactionTemplate(transactions);
    this.clock = clock;
  }

  // ---- triggers ----

  /** Refuses a trigger while ingestion is switched off; nothing has been written or called yet. */
  private void requireEnabled() {
    if (!props.enabled()) {
      throw MatchRefusedException.ingestionDisabled();
    }
  }

  /**
   * A Commissioner (or an app admin) ingests one match of the room's dataset. An unknown match is
   * refused with no run and no provider call. Throws {@link RunRefusedException} for a refused run.
   */
  public IngestionRunDto triggerForRoom(UserId caller, UUID roomId, String matchId) {
    if (matchId == null || matchId.isBlank()) {
      throw new InvalidRequestException("A match id is needed");
    }
    boolean admin = admins.isAdmin(caller);
    if (!admin) {
      roomPort.requireCommissioner(roomId, caller);
    }
    requireEnabled();
    ScoringInputsDto inputs = roomPort.ruleInputs(roomId);
    UUID datasetId = inputs.datasetId();
    if (datasetId == null || !states.matchExists(datasetId, matchId)) {
      throw MatchRefusedException.unknownMatch();
    }
    // An admin is not subject to room limits, so their run carries no room.
    return admit(
        IngestRun.Trigger.ON_DEMAND,
        caller.value(),
        admin ? null : roomId,
        datasetId,
        List.of(matchId));
  }

  /**
   * An app admin ingests the named matches of a dataset, or every match that is due when none is
   * named. The caller has already been checked as an admin.
   */
  public IngestionRunDto triggerAdmin(UserId admin, UUID datasetId, List<String> matchIds) {
    requireEnabled();
    if (datasetId == null) {
      throw new InvalidRequestException("A dataset id is needed");
    }
    // The same match named twice is one match: it would otherwise hit the run's per-match key.
    List<String> named =
        matchIds == null || matchIds.isEmpty() ? null : matchIds.stream().distinct().toList();
    if (named != null) {
      for (String id : named) {
        if (id == null || !states.matchExists(datasetId, id)) {
          throw MatchRefusedException.unknownMatch();
        }
      }
    } else if (!states.datasetsWithMatches().contains(datasetId)) {
      throw MatchRefusedException.unknownMatch();
    }
    return admit(IngestRun.Trigger.ON_DEMAND, admin.value(), null, datasetId, named);
  }

  /**
   * The nightly job: one run for every dataset with rooms, a provider and matches due. A dataset
   * that throws is logged (class name only, never a message that could hold a key) and skipped, so
   * it cannot stop the datasets after it.
   */
  public List<IngestionRunDto> triggerNightly() {
    if (!props.enabled()) {
      return List.of();
    }
    List<IngestionRunDto> started = new java.util.ArrayList<>();
    for (UUID datasetId : states.datasetsWithMatches()) {
      try {
        triggerNightly(datasetId).ifPresent(started::add);
      } catch (RuntimeException e) {
        log.error(
            "nightly ingestion for dataset {} failed: {}", datasetId, e.getClass().getSimpleName());
      }
    }
    return started;
  }

  /** The nightly run for one dataset; empty when nothing needs one. */
  public Optional<IngestionRunDto> triggerNightly(UUID datasetId) {
    if (!props.enabled()
        || roomPort.roomsOnDataset(datasetId).isEmpty()
        || runner.adapterOf(datasetId).isEmpty()
        || runner.due(datasetId, IngestRun.Trigger.NIGHTLY).isEmpty()) {
      return Optional.empty();
    }
    try {
      return Optional.of(admit(IngestRun.Trigger.NIGHTLY, null, null, datasetId, null));
    } catch (RunRefusedException e) {
      log.info("nightly run for dataset {} refused: {}", datasetId, e.code());
      return Optional.of(run(e.runId()));
    }
  }

  private IngestionRunDto admit(
      IngestRun.Trigger trigger, UUID actor, UUID roomId, UUID datasetId, List<String> matchIds) {
    UUID id = UUID.randomUUID();
    Admission admission =
        tx.execute(status -> admission(id, trigger, actor, roomId, datasetId, matchIds));
    if (admission.refused()) {
      throw new RunRefusedException(
          admission.refusal(),
          admission.activeRun() != null ? admission.activeRun() : admission.runId(),
          admission.retryAt());
    }
    try {
      executor.submit(
          () -> runner.execute(new IngestionRunner.RunRequest(id, datasetId, trigger, matchIds)));
    } catch (RuntimeException e) {
      // Not handed to the executor (it is shutting down): end the run so it cannot block the
      // dataset.
      log.error("ingestion run {} could not be started: {}", id, e.getClass().getSimpleName());
      runs.finish(id, IngestRun.Outcome.FAILED, clock.instant(), List.of(), null);
      throw e;
    }
    return run(id);
  }

  private Admission admission(
      UUID id,
      IngestRun.Trigger trigger,
      UUID actor,
      UUID roomId,
      UUID datasetId,
      List<String> matchIds) {
    Instant now = clock.instant();
    List<String> named = matchIds == null ? List.of() : matchIds;
    if (!runs.insertRunning(id, datasetId, trigger, actor, roomId, now)) {
      UUID active = runs.activeRun(datasetId).orElse(null);
      runs.insertRefused(id, datasetId, trigger, actor, roomId, now, "run_active", named.size());
      named.forEach(
          m ->
              runs.insertMatch(id, new IngestRunMatch(m, IngestRunMatch.Result.REFUSED, 0, false)));
      return new Admission(id, "run_active", active, null);
    }
    String code = null;
    Instant retryAt = null;
    if (runner.adapterOf(datasetId).isEmpty()) {
      code = "no_provider";
    } else {
      var refusal = budget.admit(trigger, roomId, id);
      if (refusal.isPresent()) {
        code = refusal.get().code();
        retryAt = refusal.get().retryAt();
      }
    }
    if (code == null) {
      return new Admission(id, null, null, null);
    }
    named.forEach(
        m -> runs.insertMatch(id, new IngestRunMatch(m, IngestRunMatch.Result.REFUSED, 0, false)));
    runs.finish(id, IngestRun.Outcome.REFUSED, now, List.of(), code);
    return new Admission(id, code, null, retryAt);
  }

  // ---- reads ----

  /** One run with its per-match results. */
  public IngestionRunDto run(UUID id) {
    IngestRun run = runs.find(id).orElseThrow(MatchRefusedException::unknownRun);
    return toDto(run, runs.matches(id));
  }

  /** The newest runs first, without per-match results. */
  public List<IngestionRunDto> runs(int limit) {
    return runs.list(Math.max(1, Math.min(limit, RUNS_LIST_MAX))).stream()
        .map(r -> toDto(r, null))
        .toList();
  }

  static IngestionRunDto toDto(IngestRun r, List<IngestRunMatch> matches) {
    var c = r.counts();
    return new IngestionRunDto(
        r.id(),
        r.datasetId(),
        r.trigger().db(),
        r.actor(),
        r.roomId(),
        r.startedAt(),
        r.endedAt(),
        r.outcome().db(),
        r.refusal(),
        r.providerCalls(),
        r.reusedFetches(),
        c.applied(),
        c.unchanged(),
        c.notCompleted(),
        c.failed(),
        c.notFetched(),
        c.refused(),
        c.held(),
        r.notFetched(),
        matches == null
            ? null
            : matches.stream()
                .map(m -> new RunMatchResultDto(m.matchId(), m.result().db(), m.held(), m.reused()))
                .toList());
  }

  // ---- boot ----

  /**
   * A run still running when the server starts was cut off by the restart (one instance, as for
   * auctions): it becomes interrupted, and the next run finishes the work.
   */
  @EventListener(ApplicationReadyEvent.class)
  void onReady() {
    // void on purpose: a listener's non-null return value is published as a new event.
    interruptStaleRuns();
  }

  /** As {@link #onReady()}; returns how many runs were interrupted. */
  public int interruptStaleRuns() {
    int n = runs.interruptRunning(clock.instant());
    if (n > 0) {
      log.warn("{} ingestion run(s) were interrupted by a restart", n);
    }
    return n;
  }

  /** Who may use the admin routes; used by the controllers. */
  public void requireAdmin(UserId caller) {
    if (!admins.isAdmin(caller)) {
      throw new RoomForbiddenException("Only an app admin can do this");
    }
  }
}
