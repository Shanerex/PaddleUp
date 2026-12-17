package com.paddleup.auction.service;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.auction.config.AuctionProperties;
import com.paddleup.auction.dto.ScheduleRequest;
import com.paddleup.auction.exception.AuctionConflictException;
import com.paddleup.auction.exception.AuctionRequestException;
import com.paddleup.auction.exception.LogWriteException;
import com.paddleup.auction.model.AuctionEvent;
import com.paddleup.auction.model.AuctionHeader;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Control;
import com.paddleup.auction.model.Decision;
import com.paddleup.auction.model.EventKind;
import com.paddleup.auction.model.Events;
import com.paddleup.auction.model.Fix;
import com.paddleup.auction.model.Intent;
import com.paddleup.auction.model.Lot;
import com.paddleup.auction.model.Outcome;
import com.paddleup.auction.model.Phase;
import com.paddleup.auction.model.Picks;
import com.paddleup.auction.model.Reason;
import com.paddleup.auction.model.RetentionPicks;
import com.paddleup.auction.model.RetentionSnapshot;
import com.paddleup.auction.model.RetentionWindow;
import com.paddleup.auction.model.SquadRules;
import com.paddleup.auction.model.Step;
import com.paddleup.auction.repository.AuctionEventRepository;
import com.paddleup.auction.repository.AuctionLotRepository;
import com.paddleup.auction.repository.AuctionRejectionRepository;
import com.paddleup.auction.repository.AuctionRepository;
import com.paddleup.auction.util.Ladder;
import com.paddleup.auction.util.SerialExecutor;
import com.paddleup.rooms.dto.AuctionInputsDto;
import com.paddleup.rooms.dto.RetentionInputsDto;
import com.paddleup.rooms.dto.RoomState;
import com.paddleup.rooms.exception.RoomConflictException;
import com.paddleup.rooms.service.AuctionRoomPort;
import com.paddleup.rooms.service.RoomLifecycle;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The single writer of one auction. Every intent, timer step and schedule change is a task on one
 * serial queue, so they apply one at a time in arrival order and no lock is needed. For each change
 * the runner decides it with the pure rules, persists the events in one transaction, applies them
 * to its in-memory state, broadcasts them and only then answers. If the log write fails nothing
 * else happens: the state is exactly as it was.
 */
final class AuctionRunner {

  private static final Logger log = LoggerFactory.getLogger(AuctionRunner.class);

  /** Most timer steps one task takes, so a clock far ahead cannot spin forever. */
  private static final int MAX_STEPS = 16;

  /** What a runner needs from the rest of the application. */
  record Deps(
      Clock clock,
      AuctionRepository headers,
      AuctionEventRepository events,
      AuctionLotRepository lots,
      AuctionRejectionRepository rejections,
      TransactionTemplate tx,
      AuctionBroadcaster broadcaster,
      Readiness readiness,
      List<BidGuard> guards,
      AuctionRoomPort port,
      RoomLifecycle lifecycle,
      AuctionProperties props,
      Executor pool) {}

  /** Room changes that must stand or fall with the events in one transaction. */
  private interface RoomWork {
    void apply();
  }

  private final UUID roomId;
  private final Deps d;
  private final SerialExecutor serial;

  private CompletableFuture<Void> queuedTick;
  private volatile AuctionState state;
  private UUID scheduledBy;
  private Instant startRefusedAt;
  private boolean pendingResume;

  private AuctionRunner(UUID roomId, Deps d, AuctionState state, AuctionHeader header) {
    this.roomId = roomId;
    this.d = d;
    this.serial = new SerialExecutor(d.pool());
    this.state = state;
    this.scheduledBy = header == null ? null : header.scheduledBy();
    this.startRefusedAt = header == null ? null : header.startRefusedAt();
    this.pendingResume = header != null;
  }

  /** Rebuilds the auction of {@code roomId} from its log; an empty one if it has none. */
  static AuctionRunner load(UUID roomId, Deps d) {
    Map<UUID, Lot> catalog = new LinkedHashMap<>();
    d.lots().byRoom(roomId).forEach(l -> catalog.put(l.playerId(), l));
    AuctionState state =
        AuctionReducer.replay(AuctionState.initial(roomId, catalog), d.events().all(roomId));
    return new AuctionRunner(roomId, d, state, d.headers().find(roomId).orElse(null));
  }

  /** The state as of the last committed event. Safe to read from any thread. */
  AuctionState state() {
    return state;
  }

  CompletableFuture<Outcome> intent(Intent intent) {
    return serial.submit(() -> handle(intent));
  }

  /** A Commissioner control; the caller has already checked the role. */
  CompletableFuture<Outcome> control(Control control) {
    return serial.submit(() -> handleControl(control));
  }

  /** A Commissioner fix for a flagged franchise after the auction ended; the role is checked. */
  CompletableFuture<Outcome> fix(Fix fix) {
    return serial.submit(() -> handleFix(fix));
  }

  /** A franchise's accelerated-round nominations. */
  CompletableFuture<Outcome> picks(Picks picks) {
    return serial.submit(() -> handlePicks(picks));
  }

  /**
   * Marks a franchise ready or not ready, on the serial queue so it cannot interleave with the
   * start of the auction that clears readiness. {@code onChange} is called there too, only when the
   * value changed. Refused unless the auction is scheduled and the caller has a franchise.
   */
  CompletableFuture<Boolean> ready(UUID franchiseId, boolean on, Consumer<UUID> onChange) {
    return serial.submit(
        () -> {
          if (state.phase() != Phase.SCHEDULED) {
            throw new AuctionConflictException(
                Reason.NOT_SCHEDULED, "Ready can only be set before the auction starts");
          }
          if (franchiseId == null) {
            throw new AuctionConflictException(
                Reason.NOT_A_FRANCHISE, "Only a franchise can mark itself ready");
          }
          boolean changed = d.readiness().set(roomId, franchiseId, on);
          if (changed) {
            onChange.accept(roomId);
          }
          return changed;
        });
  }

  /** A franchise's retention picks, decided and stored like any other intent. */
  CompletableFuture<Outcome> retention(RetentionPicks picks) {
    return serial.submit(() -> handleRetention(picks));
  }

  CompletableFuture<AuctionState> schedule(UserId actor, ScheduleRequest request) {
    return serial.submit(() -> doSchedule(actor, request));
  }

  /**
   * One clock step: go live at the start instant, close and open lots as they fall due. A tick
   * asked for while another is still waiting its turn shares it, so a slow auction never builds a
   * queue of clock steps; one that is already running does not count, since it may have read the
   * clock before this call.
   */
  synchronized CompletableFuture<Void> tick() {
    if (queuedTick == null) {
      queuedTick =
          serial.submit(
              () -> {
                startTick();
                doTick();
                return null;
              });
    }
    return queuedTick;
  }

  private synchronized void startTick() {
    queuedTick = null;
  }

  /**
   * The server clock, cut to microseconds: that is all a timestamptz keeps, so a time used by the
   * live state is exactly the time a replay of the stored log reads back.
   */
  private Instant now() {
    return d.clock().instant().truncatedTo(ChronoUnit.MICROS);
  }

  // ---- everything below happens on the serial queue ----

  private Outcome handle(Intent intent) {
    return decideAndCommit(
        intent.actor(),
        intent.intentId(),
        intent.lot(),
        (state, now) -> IntentRules.decide(state, intent, now, d.guards()),
        null);
  }

  /**
   * A control is decided like a bid: by the pure rules, stored once under its intent id, then
   * broadcast. Start now in the lobby is refused with no event when the room is not ready; else it
   * logs {@code start_now} first and then goes live (a go-live that is refused later still logs
   * {@code start_refused} after it).
   */
  private Outcome handleControl(Control control) {
    return decideAndCommit(
        control.actor(),
        control.intentId(),
        control.lot(),
        (state, now) -> {
          if (startsFromLobby(state, control)) {
            // A Start now the room cannot honour logs nothing, so the schedule stands.
            d.port()
                .auctionRefusal(roomId)
                .ifPresent(
                    reason -> {
                      throw new AuctionConflictException(
                          AuctionConflictException.NOT_READY, reason);
                    });
          }
          if (control.action() == Control.Action.CLOSE_RETENTION) {
            return RetentionPlay.decideClose(
                state, control, now, kept -> d.port().poolRefusal(roomId, kept));
          }
          return ControlRules.decide(state, control, now, d.props().resumeLobby());
        },
        (before, now) -> {
          if (startsFromLobby(before, control)) {
            goLiveAfterStartNow(now);
          }
        });
  }

  private static boolean startsFromLobby(AuctionState state, Control control) {
    return control.action() == Control.Action.START_NOW && state.phase() == Phase.SCHEDULED;
  }

  /**
   * {@code start_now} is already stored, so the control has happened whatever the go-live does: a
   * failed write must not turn the answer into an error, since a resend would then be answered as
   * accepted anyway. The stored time is now, so the next tick goes live.
   */
  private void goLiveAfterStartNow(Instant now) {
    try {
      goLive(now);
    } catch (LogWriteException e) {
      log.warn("Auction {} start now is logged but going live failed; the tick retries", roomId, e);
    }
  }

  private Outcome handleFix(Fix fix) {
    return decideAndCommit(
        fix.actor(),
        fix.intentId(),
        fix.lot(),
        (state, now) -> SummaryRules.decide(state, fix, now),
        null);
  }

  private Outcome handleRetention(RetentionPicks picks) {
    return decideAndCommit(
        picks.actor(),
        picks.intentId(),
        0,
        (state, now) -> RetentionPlay.decidePicks(state, picks, now),
        null);
  }

  private Outcome handlePicks(Picks picks) {
    return decideAndCommit(
        picks.actor(),
        picks.intentId(),
        0,
        (state, now) -> ControlRules.decidePicks(state, picks, now),
        null);
  }

  /**
   * The one path every intent takes: answer a repeated intent id with its first answer, bring the
   * timers up to date, decide with the pure {@code rule}, then store and apply the events (and only
   * then {@code afterCommit}, given the state the rule saw) or store the refusal. A phase error is
   * thrown and stores nothing.
   */
  private Outcome decideAndCommit(
      UUID actor,
      UUID intentId,
      int lot,
      BiFunction<AuctionState, Instant, Decision> rule,
      BiConsumer<AuctionState, Instant> afterCommit) {
    Instant now = now();
    resumeIfPending(now);
    Outcome prior = prior(actor, intentId);
    if (prior != null) {
      return prior;
    }
    advanceTimers(now);
    AuctionState before = state;
    return switch (rule.apply(before, now)) {
      case Decision.Accepted accepted -> {
        commit(accepted.events(), scheduledBy, null);
        if (afterCommit != null) {
          afterCommit.accept(before, now);
        }
        yield outcome(accepted.events().get(0));
      }
      case Decision.Rejected rejected -> reject(actor, intentId, lot, now, rejected.reason());
      case Decision.PhaseError phase ->
          throw new AuctionConflictException(phase.code(), phase.code());
    };
  }

  /**
   * Stores the rejection, then answers with it, so a resend of this intent id gets the same answer
   * even after a restart. If it cannot be stored nothing is answered and the client may retry.
   */
  private Outcome reject(UUID actor, UUID intentId, int lot, Instant now, String reason) {
    Outcome out = Outcome.rejected(lot, reason);
    try {
      d.rejections().append(roomId, actor, intentId, out, now);
    } catch (DataAccessException e) {
      throw new LogWriteException(e);
    }
    return out;
  }

  /** The first answer to this intent id, if it was already decided. */
  private Outcome prior(UUID actor, UUID intentId) {
    Optional<Outcome> rejected = d.rejections().find(roomId, actor, intentId);
    if (rejected.isPresent()) {
      return rejected.get();
    }
    Optional<AuctionEvent> logged = d.events().byIntent(roomId, actor, intentId);
    return logged.map(this::outcome).orElse(null);
  }

  /** The answer for an accepted event; a bid also names the next amount, as its broadcast does. */
  private Outcome outcome(AuctionEvent e) {
    boolean bid = e.kind() == EventKind.BID_ACCEPTED;
    return Outcome.accepted(
        e.lot() == null ? 0 : e.lot(),
        e.seq(),
        bid ? e.number("amount") : null,
        bid ? e.instant("deadline") : null,
        bid ? Ladder.next(state.ladder(), e.number("amount")) : null);
  }

  private AuctionState doSchedule(UserId actor, ScheduleRequest request) {
    Instant now = now();
    Instant startsAt = request == null ? null : request.startsAt();
    if (startsAt == null || !startsAt.isAfter(now)) {
      throw new AuctionRequestException("startsAt", "The start must be in the future");
    }
    Phase phase = state.phase();
    if (phase != Phase.NONE && phase != Phase.SCHEDULED) {
      throw new AuctionConflictException(
          AuctionConflictException.LOCKED,
          "The auction is already live, so it cannot be scheduled");
    }
    long seq = state.lastSeq() + 1;
    if (phase == Phase.NONE) {
      var inputs = d.port().retentionInputs(roomId);
      String mode = request.mode() == null ? inputs.defaultMode() : request.mode();
      if (!"fresh".equals(mode) && !"continue".equals(mode)) {
        throw new AuctionRequestException("mode", "The mode must be fresh or continue");
      }
      if ("continue".equals(mode)) {
        // Refused early, without a lock, when the request is plainly bad.
        continueEvent(seq, now, actor, startsAt, request.retentionCloseAt(), inputs);
        scheduleContinue(seq, now, actor, startsAt, request.retentionCloseAt());
        return state;
      }
      commitSchedule(Events.scheduledFresh(seq, now, actor.value(), startsAt), actor, true);
    } else {
      checkReschedule(request, now);
      commitSchedule(
          Events.rescheduled(seq, now, actor.value(), state.startsAt(), startsAt), actor, false);
    }
    return state;
  }

  /**
   * A Continue schedule. The retention inputs (previous squads, costs, retention settings, purse)
   * are read in the same transaction that takes the room's row lock and marks the room scheduled;
   * squad and config saves take that lock too, so a save is either in the snapshot or refused.
   */
  private void scheduleContinue(
      long seq, Instant now, UserId actor, Instant startsAt, Instant closeAt) {
    commit(
        () -> {
          Optional<String> refusal = d.port().auctionRefusal(roomId);
          if (refusal.isPresent()) {
            throw new AuctionConflictException(AuctionConflictException.NOT_READY, refusal.get());
          }
          d.port().markScheduled(roomId, actor);
          AuctionEvent event =
              continueEvent(seq, now, actor, startsAt, closeAt, d.port().retentionInputs(roomId));
          d.port().setRetentionLocked(roomId, true);
          return List.of(event);
        },
        actor.value());
  }

  /** Stores one schedule event with its room change in a transaction. */
  private void commitSchedule(AuctionEvent event, UserId actor, boolean first) {
    commit(
        List.of(event),
        actor.value(),
        () -> {
          Optional<String> refusal = d.port().auctionRefusal(roomId);
          if (refusal.isPresent()) {
            throw new AuctionConflictException(AuctionConflictException.NOT_READY, refusal.get());
          }
          if (first) {
            d.port().markScheduled(roomId, actor);
          }
        });
  }

  /** The {@code scheduled} event of a Continue schedule, or the reason it is refused. */
  private AuctionEvent continueEvent(
      long seq,
      Instant now,
      UserId actor,
      Instant startsAt,
      Instant closeAt,
      RetentionInputsDto inputs) {
    if (closeAt == null) {
      throw new AuctionRequestException("retentionCloseAt", "A retention close is required");
    }
    if (!closeAt.isAfter(now)) {
      throw new AuctionRequestException("retentionCloseAt", "The retention close is in the past");
    }
    if (!closeAt.isBefore(startsAt)) {
      throw new AuctionRequestException(
          "retentionCloseAt", "The retention close must be before the start");
    }
    if (inputs.squads().stream().allMatch(sq -> sq.players().isEmpty())) {
      throw new AuctionConflictException(
          Reason.NO_PREVIOUS_SQUAD,
          "No franchise has a previous squad; set one or schedule a fresh auction");
    }
    List<RetentionSnapshot.Player> players = new ArrayList<>();
    for (var squad : inputs.squads()) {
      for (var m : squad.players()) {
        players.add(
            new RetentionSnapshot.Player(
                m.playerId(),
                squad.franchiseId(),
                m.name(),
                m.country(),
                m.role(),
                m.tags(),
                m.customCost()));
      }
    }
    var snapshot =
        new RetentionSnapshot(
            inputs.maxRetentions(),
            inputs.tagLimits(),
            inputs.costMode(),
            inputs.slabs().stream()
                .map(sl -> new RetentionSnapshot.Slab(sl.tag(), sl.prices()))
                .toList(),
            inputs.purse(),
            players);
    if (snapshot.custom() && players.stream().anyMatch(p -> p.customCost() == null)) {
      throw new AuctionConflictException(
          Reason.NO_COST, "Set a cost for every previous-squad player or use slab costs");
    }
    return Events.scheduledContinue(seq, now, actor.value(), startsAt, closeAt, snapshot);
  }

  /** A reschedule changes the start only: the mode and the close are fixed, and the close leads. */
  private void checkReschedule(ScheduleRequest request, Instant now) {
    String current = state.retention() == null ? "fresh" : "continue";
    if (request.mode() != null && !request.mode().equals(current)) {
      throw new AuctionConflictException(
          AuctionConflictException.MODE_LOCKED, "The mode cannot change once scheduled");
    }
    RetentionWindow w = state.retention();
    if (w == null) {
      return;
    }
    if (request.retentionCloseAt() != null && !request.retentionCloseAt().equals(w.closeAt())) {
      throw new AuctionConflictException(
          AuctionConflictException.MODE_LOCKED, "The retention close cannot change once scheduled");
    }
    if (w.open() && !request.startsAt().isAfter(w.closeAt())) {
      throw new AuctionRequestException("startsAt", "The start must be after the retention close");
    }
  }

  private void doTick() {
    Instant now = now();
    resumeIfPending(now);
    switch (state.phase()) {
      case SCHEDULED -> {
        closeRetentionIfDue(now);
        if (state.startRefusal() == null
            && !state.retentionOpen()
            && !now.isBefore(state.startsAt())) {
          goLive(now);
        }
      }
      case LIVE, ADJOURNED, RESUME_LOBBY -> advanceTimers(now);
      default -> {}
    }
  }

  /** After a restart: a lot whose deadline passed while the server was down gets a fresh T_bid. */
  private void resumeIfPending(Instant now) {
    if (!pendingResume) {
      return;
    }
    pendingResume = false;
    List<AuctionEvent> resume = TimerRules.resume(state, now);
    if (!resume.isEmpty()) {
      commit(resume, scheduledBy, null);
    }
  }

  /** The retention window closes by itself at its close instant. */
  private void closeRetentionIfDue(Instant now) {
    if (RetentionPlay.due(state, now)) {
      commit(
          RetentionPlay.close(state, now, null, null, kept -> d.port().poolRefusal(roomId, kept)),
          scheduledBy,
          null);
    }
  }

  private void advanceTimers(Instant now) {
    closeRetentionIfDue(now);
    for (int i = 0; i < MAX_STEPS; i++) {
      List<AuctionEvent> due = TimerRules.due(state, now, d.props().resumeLobby(), d.guards());
      if (due.isEmpty()) {
        return;
      }
      commit(due, scheduledBy, null);
    }
  }

  /** The outcome of a go-live attempt: a refusal reason, or the events that started the auction. */
  private record Start(String refusal, List<AuctionEvent> events, AuctionState next) {}

  private void goLive(Instant now) {
    Start start;
    try {
      start = d.tx().execute(status -> startInTransaction(now));
    } catch (RoomConflictException e) {
      refuse(now, e.getMessage());
      return;
    } catch (DataAccessException | TransactionException e) {
      throw new LogWriteException(e);
    }
    if (start.refusal() != null) {
      refuse(now, start.refusal());
      return;
    }
    applied(start.events(), start.next(), scheduledBy);
  }

  /**
   * Freezes the room into the auction in one transaction: the room moves to live, the lot cards are
   * stored, and the snapshot event and the first lot are logged. The room row stays locked from the
   * first read, so pool and config writes wait for it.
   */
  private Start startInTransaction(Instant now) {
    AuctionInputsDto inputs = d.port().liveInputs(roomId);
    Optional<String> refusal = d.port().auctionRefusal(roomId);
    if (refusal.isPresent()) {
      return new Start(refusal.get(), null, null);
    }
    RetentionWindow window = state.retention();
    if (window != null && window.open()) {
      return new Start("The retention window is still open", null, null);
    }
    Set<UUID> active = new HashSet<>();
    inputs.franchises().forEach(f -> active.add(f.id()));
    // What each franchise kept; a franchise that has since left keeps nothing and its players stay
    // in the pool.
    List<Kept> kept = new ArrayList<>();
    if (window != null) {
      window
          .applied()
          .forEach(
              (franchise, list) -> {
                if (active.contains(franchise)) {
                  list.forEach(r -> kept.add(new Kept(franchise, r.playerId(), r.cost())));
                }
              });
    }
    Set<UUID> keptIds = new HashSet<>();
    Map<UUID, UUID> keptBy = new LinkedHashMap<>();
    kept.forEach(
        k -> {
          keptIds.add(k.player());
          keptBy.put(k.player(), k.franchise());
        });
    if (!keptIds.isEmpty()) {
      Optional<String> short_ = d.port().poolRefusal(roomId, keptBy);
      if (short_.isPresent()) {
        return new Start(short_.get(), null, null);
      }
    }
    List<Lot> lots = new ArrayList<>();
    for (AuctionInputsDto.Player p : inputs.players()) {
      if (!keptIds.contains(p.id())) {
        lots.add(card(lots.size() + 1, p));
      }
    }
    // Retained players are numbered after every lot that is played; they are never opened.
    Map<UUID, AuctionInputsDto.Player> byId = new LinkedHashMap<>();
    inputs.players().forEach(p -> byId.put(p.id(), p));
    for (Kept k : kept) {
      AuctionInputsDto.Player p = byId.get(k.player());
      if (p == null) {
        return new Start("A retained player is no longer in the pool", null, null);
      }
      lots.add(card(lots.size() + 1, p));
    }
    d.lifecycle().advance(roomId, RoomState.AUCTION_LIVE, new UserId(scheduledBy));
    if (window != null) {
      d.port().setRetentionLocked(roomId, false);
    }
    d.lots().insertAll(roomId, lots);

    Map<UUID, Long> purses = new LinkedHashMap<>();
    inputs.franchises().forEach(f -> purses.put(f.id(), inputs.config().purse()));
    kept.forEach(k -> purses.merge(k.franchise(), -k.cost(), Long::sum));
    List<Step> ladder =
        inputs.config().incrementLadder().stream().map(s -> new Step(s.from(), s.step())).toList();
    int lotSeconds = inputs.config().lotSeconds();
    long seq = state.lastSeq() + 1;
    List<UUID> playable =
        lots.subList(0, lots.size() - kept.size()).stream().map(Lot::playerId).toList();
    List<AuctionEvent> events =
        List.of(
            Events.auctionStarted(
                seq,
                now,
                ladder,
                lotSeconds,
                inputs.config().gapSeconds(),
                purses,
                playable,
                squadRules(inputs),
                retentionPayload(window, kept, active, inputs)),
            Events.lotOpened(seq + 1, now, 1, now.plus(Duration.ofSeconds(lotSeconds))));

    AuctionState.Builder frozen = state.edit();
    frozen.catalog = byPlayer(lots);
    AuctionState next = AuctionReducer.replay(frozen.build(), events);
    store(events, next, scheduledBy);
    return new Start(null, events, next);
  }

  /** A retained player: the franchise that keeps it and what it was charged. */
  private record Kept(UUID franchise, UUID player, long cost) {}

  private static Lot card(int no, AuctionInputsDto.Player p) {
    return new Lot(
        no,
        p.id(),
        p.name(),
        p.country(),
        p.role(),
        p.tags(),
        p.set(),
        p.position(),
        p.basePrice(),
        p.stats());
  }

  /**
   * The retention part of the go-live payload: the retained players and the frozen right-to-match
   * rules (timers, cards, tag use, tag limits and where each unretained player came from). Empty
   * for a Fresh schedule.
   */
  private static Map<String, Object> retentionPayload(
      RetentionWindow window, List<Kept> kept, Set<UUID> active, AuctionInputsDto inputs) {
    if (window == null) {
      return Map.of();
    }
    Map<String, Object> out = new LinkedHashMap<>();
    out.put(
        "retained",
        kept.stream()
            .map(
                k ->
                    Map.<String, Object>of(
                        "franchise", k.franchise().toString(),
                        "player", k.player().toString(),
                        "price", k.cost()))
            .toList());
    Map<String, Object> cards = new LinkedHashMap<>();
    window
        .cards()
        .forEach(
            (f, n) -> {
              if (active.contains(f)) {
                cards.put(f.toString(), n);
              }
            });
    Map<String, Object> tagUsed = new LinkedHashMap<>();
    for (Kept k : kept) {
      @SuppressWarnings("unchecked")
      Map<String, Object> perTag =
          (Map<String, Object>)
              tagUsed.computeIfAbsent(
                  k.franchise().toString(), x -> new LinkedHashMap<String, Object>());
      window
          .snapshot()
          .player(k.player())
          .ifPresent(
              p ->
                  window
                      .snapshot()
                      .tagLimits()
                      .keySet()
                      .forEach(
                          tag -> {
                            if (p.tags().contains(tag)) {
                              perTag.merge(tag, 1, (a, b) -> (Integer) a + (Integer) b);
                            }
                          }));
    }
    Map<String, Object> prev = new LinkedHashMap<>();
    window
        .prevFranchise()
        .forEach(
            (player, f) -> {
              if (active.contains(f)) {
                prev.put(player.toString(), f.toString());
              }
            });
    Map<String, Object> rtm = new LinkedHashMap<>();
    rtm.put("invokeSeconds", inputs.config().rtmInvokeSeconds());
    rtm.put("raiseSeconds", inputs.config().rtmRaiseSeconds());
    rtm.put("matchSeconds", inputs.config().rtmMatchSeconds());
    rtm.put("cards", cards);
    rtm.put("tagUsed", tagUsed);
    rtm.put("tagLimits", new LinkedHashMap<String, Object>(window.snapshot().tagLimits()));
    rtm.put("prevFranchise", prev);
    out.put("rtm", rtm);
    return out;
  }

  /** The squad rules frozen with the go-live event, so a later room edit changes no decision. */
  private static SquadRules squadRules(AuctionInputsDto inputs) {
    var config = inputs.config();
    return new SquadRules(
        config.squadMin(),
        config.squadMax(),
        config.roleMinimums(),
        inputs.quotas().stream()
            .map(q -> new SquadRules.Quota(q.category(), q.tag(), q.max()))
            .toList());
  }

  private static Map<UUID, Lot> byPlayer(List<Lot> lots) {
    Map<UUID, Lot> catalog = new LinkedHashMap<>();
    lots.forEach(l -> catalog.put(l.playerId(), l));
    return catalog;
  }

  /** The room cannot go live now: log it once, stay scheduled, wait for a reschedule. */
  private void refuse(Instant now, String reason) {
    log.info("Auction {} start refused: {}", roomId, reason);
    commit(List.of(Events.startRefused(state.lastSeq() + 1, now, reason)), scheduledBy, null);
  }

  // ---- persisting ----

  /**
   * Persists {@code events} and applies them. {@code txWork} goes first in the same transaction
   * (room changes that must stand or fall with the events). On any failure to write, nothing is
   * applied or broadcast and the state stays as it was.
   */
  private void commit(List<AuctionEvent> events, UUID by, RoomWork txWork) {
    AuctionState next = AuctionReducer.replay(state, events);
    try {
      d.tx()
          .executeWithoutResult(
              status -> {
                if (txWork != null) {
                  txWork.apply();
                }
                store(events, next, by);
              });
    } catch (DataAccessException | TransactionException e) {
      throw new LogWriteException(e);
    }
    applied(events, next, by);
  }

  /** As {@link #commit}, with the events built inside the transaction, after its room lock. */
  private void commit(java.util.function.Supplier<List<AuctionEvent>> build, UUID by) {
    List<AuctionEvent> events = new ArrayList<>();
    AuctionState[] next = new AuctionState[1];
    try {
      d.tx()
          .executeWithoutResult(
              status -> {
                events.clear();
                events.addAll(build.get());
                next[0] = AuctionReducer.replay(state, events);
                store(events, next[0], by);
              });
    } catch (DataAccessException | TransactionException e) {
      throw new LogWriteException(e);
    }
    applied(events, next[0], by);
  }

  /** Appends the events and moves the header, inside the caller's transaction. */
  private void store(List<AuctionEvent> events, AuctionState next, UUID by) {
    for (AuctionEvent e : events) {
      d.events().append(roomId, e);
    }
    AuctionHeader header =
        new AuctionHeader(
            roomId, next.phase(), next.startsAt(), by, refusedAt(events, next), next.lastSeq());
    if (!d.headers().upsert(header, state.lastSeq(), now())) {
      throw new LogWriteException("The auction log moved under this writer");
    }
  }

  private Instant refusedAt(List<AuctionEvent> events, AuctionState next) {
    Instant at = startRefusedAt;
    for (AuctionEvent e : events) {
      if (e.kind() == EventKind.START_REFUSED) {
        at = e.at();
      }
    }
    return next.startRefusal() == null ? null : at;
  }

  private void applied(List<AuctionEvent> events, AuctionState next, UUID by) {
    this.state = next;
    this.scheduledBy = by;
    this.startRefusedAt = refusedAt(events, next);
    if (events.stream().anyMatch(e -> e.kind() == EventKind.AUCTION_STARTED)) {
      d.readiness().clear(roomId);
    }
    d.broadcaster().events(roomId, events, next);
  }
}
