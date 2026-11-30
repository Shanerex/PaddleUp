package com.paddleup.scoring.service;

import com.paddleup.scoring.config.IngestionProperties;
import com.paddleup.scoring.model.IngestRun;
import com.paddleup.scoring.repository.IngestRunRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The provider quota rules, all derived from the run records. Every check and every spend takes one
 * global lock, so concurrent runs cannot both spend the last call. A UTC day is the unit. All calls
 * together stay within the daily budget; the nightly run may use all of it, while every other run
 * may make at most the daily budget minus the nightly reserve of its own (nightly calls do not
 * count toward that share). A room's Commissioner runs also obey a cooldown and a per-room daily
 * budget; an app admin's runs carry no room and so skip those. A run is capped at its own call
 * budget.
 */
@Service
class IngestionBudget {

  static final String COOLDOWN = "cooldown";
  static final String ROOM_BUDGET = "room_budget";
  static final String DAILY_BUDGET = "daily_budget";
  static final String RUN_CAP = "run_cap";

  /** Why a trigger or a call was refused, and when to try again when that is known. */
  record Refusal(String code, Instant retryAt) {}

  private final IngestRunRepository runs;
  private final IngestionProperties props;
  private final Clock clock;

  IngestionBudget(IngestRunRepository runs, IngestionProperties props, Clock clock) {
    this.runs = runs;
    this.props = props;
    this.clock = clock;
  }

  /**
   * Whether a new run of this kind may start now: the room cooldown and daily budget when it has a
   * room, and the global budget for its kind. {@code self} is the new run's own row.
   */
  @Transactional
  Optional<Refusal> admit(IngestRun.Trigger trigger, UUID roomId, UUID self) {
    runs.lockBudget();
    Instant now = clock.instant();
    Instant from = dayStart(now);
    Instant tomorrow = from.plus(Duration.ofDays(1));
    if (roomId != null) {
      Optional<Instant> last = runs.lastRoomRunStart(roomId, self);
      if (last.isPresent() && last.get().plus(props.commissionerCooldown()).isAfter(now)) {
        return Optional.of(new Refusal(COOLDOWN, last.get().plus(props.commissionerCooldown())));
      }
      if (runs.roomCallsBetween(roomId, from, tomorrow) >= props.roomDailyCalls()) {
        return Optional.of(new Refusal(ROOM_BUDGET, tomorrow));
      }
    }
    if (overDailyBudget(trigger, from, tomorrow)) {
      return Optional.of(new Refusal(DAILY_BUDGET, tomorrow));
    }
    return Optional.empty();
  }

  /**
   * Spends one provider call for the run, or says why it may not: its own call cap, the global
   * daily budget for its kind or its room's daily budget. A spend is counted before the call, so a
   * call that then fails still counts, as it does at the provider.
   */
  @Transactional
  Optional<String> spendCall(UUID runId) {
    runs.lockBudget();
    IngestRun run = runs.find(runId).orElseThrow();
    Instant from = dayStart(clock.instant());
    Instant tomorrow = from.plus(Duration.ofDays(1));
    if (run.providerCalls() >= props.runCallCap()) {
      return Optional.of(RUN_CAP);
    }
    if (overDailyBudget(run.trigger(), from, tomorrow)) {
      return Optional.of(DAILY_BUDGET);
    }
    if (run.roomId() != null
        && runs.roomCallsBetween(run.roomId(), from, tomorrow) >= props.roomDailyCalls()) {
      return Optional.of(ROOM_BUDGET);
    }
    runs.addProviderCall(runId, clock.instant());
    return Optional.empty();
  }

  /**
   * Every run is held to the daily total. A run that is not the nightly job is also held to its own
   * share (daily minus the nightly reserve), which only other non-nightly calls use up: the nightly
   * job's calls never count against it.
   */
  private boolean overDailyBudget(IngestRun.Trigger trigger, Instant from, Instant to) {
    if (runs.callsBetween(from, to) >= props.dailyCalls()) {
      return true;
    }
    return trigger != IngestRun.Trigger.NIGHTLY
        && runs.onDemandCallsBetween(from, to) >= props.onDemandDailyCalls();
  }

  static Instant dayStart(Instant now) {
    return LocalDate.ofInstant(now, ZoneOffset.UTC).atStartOfDay(ZoneOffset.UTC).toInstant();
  }
}
