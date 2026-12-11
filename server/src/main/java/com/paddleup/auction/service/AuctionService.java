package com.paddleup.auction.service;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.auction.config.AuctionProperties;
import com.paddleup.auction.dto.AuctionEventDto;
import com.paddleup.auction.dto.AuctionStateDto;
import com.paddleup.auction.dto.AuditDto;
import com.paddleup.auction.dto.AuditEntryDto;
import com.paddleup.auction.dto.BidLockDto;
import com.paddleup.auction.dto.BidRequest;
import com.paddleup.auction.dto.ControlRequest;
import com.paddleup.auction.dto.EventsDto;
import com.paddleup.auction.dto.FixRequest;
import com.paddleup.auction.dto.IntentResultDto;
import com.paddleup.auction.dto.PassRequest;
import com.paddleup.auction.dto.PicksRequest;
import com.paddleup.auction.dto.PresenceDto;
import com.paddleup.auction.dto.ReadyRequest;
import com.paddleup.auction.dto.RetentionRequest;
import com.paddleup.auction.dto.RtmRequest;
import com.paddleup.auction.dto.ScheduleRequest;
import com.paddleup.auction.dto.SummaryDto;
import com.paddleup.auction.dto.TicketDto;
import com.paddleup.auction.exception.AuctionBusyException;
import com.paddleup.auction.exception.AuctionConflictException;
import com.paddleup.auction.exception.AuctionNotFoundException;
import com.paddleup.auction.exception.AuctionRequestException;
import com.paddleup.auction.model.AuctionEvent;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Control;
import com.paddleup.auction.model.Fix;
import com.paddleup.auction.model.Intent;
import com.paddleup.auction.model.Phase;
import com.paddleup.auction.model.Picks;
import com.paddleup.auction.model.Reason;
import com.paddleup.auction.model.RetentionPicks;
import com.paddleup.auction.repository.AuctionEventRepository;
import com.paddleup.rooms.dto.RoomAccessDto;
import com.paddleup.rooms.dto.RoomConfigDto;
import com.paddleup.rooms.dto.RoomState;
import com.paddleup.rooms.exception.RoomForbiddenException;
import com.paddleup.rooms.service.AuctionRoomPort;
import com.paddleup.rooms.service.PreviousSquadService;
import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.springframework.stereotype.Service;

/**
 * What the controller calls. It checks who the caller is in the room through the rooms port, then
 * hands the work to the room's single-writer runner. Clients send intents only: the franchise, the
 * time and every outcome come from the server.
 */
@Service
public class AuctionService {

  private final AuctionRoomPort port;
  private final AuctionRegistry registry;
  private final AuctionEventRepository events;
  private final Presence presence;
  private final Readiness readiness;
  private final AuctionBroadcaster broadcaster;
  private final StompTicketService tickets;
  private final List<BidGuard> guards;
  private final SeasonStartedPort season;
  private final AuctionProperties props;
  private final Clock clock;

  AuctionService(
      AuctionRoomPort port,
      AuctionRegistry registry,
      AuctionEventRepository events,
      Presence presence,
      Readiness readiness,
      AuctionBroadcaster broadcaster,
      StompTicketService tickets,
      List<BidGuard> guards,
      SeasonStartedPort season,
      AuctionProperties props,
      Clock clock) {
    this.port = port;
    this.registry = registry;
    this.events = events;
    this.presence = presence;
    this.readiness = readiness;
    this.broadcaster = broadcaster;
    this.tickets = tickets;
    this.guards = List.copyOf(guards);
    this.season = season;
    this.props = props;
    this.clock = clock;
  }

  /** Schedules or reschedules the start. Commissioner only. */
  public AuctionStateDto schedule(UserId caller, UUID roomId, ScheduleRequest request) {
    RoomAccessDto access = port.access(roomId, caller);
    if (!access.commissioner()) {
      throw new RoomForbiddenException("Only the Commissioner can do this");
    }
    if (request == null || request.startsAt() == null) {
      throw new AuctionRequestException("startsAt", "A start time is required");
    }
    AuctionState state =
        withLivePoolShort(roomId, await(registry.runner(roomId).schedule(caller, request)));
    return AuctionViews.state(
        state,
        clock.instant(),
        presence.connected(roomId),
        readiness.ready(roomId),
        List.of(),
        access.franchiseId(),
        access.commissioner(),
        props.resumeLobby());
  }

  /** Full state for a member; 404 until an auction is scheduled. */
  public AuctionStateDto state(UserId caller, UUID roomId) {
    RoomAccessDto access = port.access(roomId, caller);
    AuctionState state = registry.runner(roomId).state();
    if (state.phase() == Phase.NONE) {
      throw new AuctionNotFoundException();
    }
    state = withLivePoolShort(roomId, state);
    return AuctionViews.state(
        state,
        clock.instant(),
        presence.connected(roomId),
        readiness.ready(roomId),
        bidLimits(state, access.franchiseId()),
        access.franchiseId(),
        access.commissioner(),
        props.resumeLobby());
  }

  /**
   * Before go-live the pool-short warning is read from the pool as it is now, not from the close
   * event, so it clears once the Commissioner fixes the pool (and shows if it later falls short).
   */
  private AuctionState withLivePoolShort(UUID roomId, AuctionState state) {
    var w = state.retention();
    if (w == null || w.open() || state.phase() != Phase.SCHEDULED) {
      return state;
    }
    Map<UUID, UUID> kept = new LinkedHashMap<>();
    w.applied().forEach((franchise, list) -> list.forEach(r -> kept.put(r.playerId(), franchise)));
    String reason = port.poolRefusal(roomId, kept).orElse(null);
    if (java.util.Objects.equals(reason, w.poolShort())) {
      return state;
    }
    AuctionState.Builder b = state.edit();
    b.retention = w.withPoolShort(reason);
    return b.build();
  }

  /**
   * Every bid guard's limit on the viewer's franchise for the open lot, in guard order, so the
   * client can tell which amounts it cannot bid as the price climbs, with no reread. Empty when no
   * lot is open, the viewer has no franchise, or it has passed. Sent to the leader too: once
   * outbid, its lock must show at once.
   */
  private List<BidLockDto> bidLimits(AuctionState state, UUID franchiseId) {
    if (AuctionViews.nextBid(state) == null
        || franchiseId == null
        || !state.purses().containsKey(franchiseId)
        || state.passedBy().contains(franchiseId)) {
      return List.of();
    }
    return guards.stream()
        .flatMap(g -> g.limit(state, franchiseId).stream())
        .map(l -> new BidLockDto(l.reason(), l.role(), l.category(), l.cap(), l.above()))
        .toList();
  }

  /** Events with a seq above {@code after}, at most {@code limit}. */
  public EventsDto events(UserId caller, UUID roomId, long after, Integer limit) {
    RoomAccessDto access = port.access(roomId, caller);
    UUID viewer = access.franchiseId();
    boolean commissioner = access.commissioner();
    int max = props.eventsPageMax();
    int page = limit == null ? max : Math.max(1, Math.min(limit, max));
    if (after < 0) {
      throw new AuctionRequestException("after", "Must be 0 or more");
    }
    AuctionState state = registry.runner(roomId).state();
    List<AuctionEvent> found = events.after(roomId, after, page + 1);
    boolean more = found.size() > page;
    var now = clock.instant();
    List<AuctionEventDto> dtos =
        found.stream()
            .limit(page)
            .map(e -> AuctionViews.event(e, state, null, viewer, commissioner))
            .toList();
    long last = dtos.isEmpty() ? Math.max(after, 0) : dtos.get(dtos.size() - 1).seq();
    return new EventsDto(dtos, last, more, now);
  }

  /**
   * The audit log for any room member (a non-member gets 404): bids, passes, lifelines, RTM and
   * admin actions in time order, filtered by {@code kind}. Empty before there is anything to show.
   */
  public AuditDto audit(UserId caller, UUID roomId, String kind, long after, Integer limit) {
    RoomAccessDto access = port.access(roomId, caller);
    UUID viewer = access.franchiseId();
    AuditViews.Filter filter =
        AuditViews.Filter.fromValue(kind == null ? "all" : kind)
            .orElseThrow(() -> new AuctionRequestException("kind", "Unknown filter"));
    int max = props.eventsPageMax();
    int page = limit == null ? max : Math.max(1, Math.min(limit, max));
    boolean withLog = filter == AuditViews.Filter.ALL || filter == AuditViews.Filter.ADMIN;
    List<AuditEntryDto> log =
        withLog
            ? retentionEntries(roomId, !access.commissioner() && squadsPrivate(roomId))
            : List.of();
    // A negative cursor is the seq of a room log row; room log rows all come before the events.
    int logFrom = 0;
    long eventsAfter = after;
    if (after < 0) {
      int at = -1;
      for (int i = 0; i < log.size(); i++) {
        if (log.get(i).seq() == after) {
          at = i;
        }
      }
      if (at < 0) {
        throw new AuctionRequestException(
            "after", "That cursor is not in this filter's list; start again from the top");
      }
      logFrom = at + 1;
      eventsAfter = 0;
    } else if (after > 0) {
      logFrom = log.size();
    }
    List<AuditEntryDto> entries =
        new ArrayList<>(log.subList(logFrom, Math.min(log.size(), logFrom + page)));
    int room = page - entries.size();
    List<String> kinds = AuditViews.kinds(filter, access.commissioner());
    boolean more = logFrom + entries.size() < log.size();
    if (!kinds.isEmpty() && (room > 0 || !more)) {
      List<AuctionEvent> found = events.afterOfKinds(roomId, kinds, eventsAfter, room + 1);
      AuctionState state = registry.runner(roomId).state();
      found.stream()
          .limit(room)
          .map(e -> AuditViews.entry(e, state, viewer, access.commissioner()))
          .forEach(entries::add);
      more = found.size() > room;
    }
    long last = entries.isEmpty() ? after : entries.get(entries.size() - 1).seq();
    return new AuditDto(entries, last, more, clock.instant());
  }

  /**
   * The room log's retention entries (a previous squad or a retention setting saved), as admin
   * audit rows. They were all written before the schedule, so they come first; their seq is the
   * negated log id, which cannot clash with an event's.
   */
  private List<AuditEntryDto> retentionEntries(UUID roomId, boolean hideSquads) {
    return port.retentionLog(roomId).stream()
        .map(
            e -> {
              // Previous squads stay private until the window closes: a manager sees that one was
              // saved, not whose or how big.
              boolean hide = hideSquads && e.kind().equals("retention_squad_saved");
              Map<String, Object> detail = new LinkedHashMap<>();
              if (!hide && e.detail().get("players") instanceof List<?> players) {
                detail.put("count", players.size());
              }
              if (e.detail().get("costMode") != null) {
                detail.put("costMode", e.detail().get("costMode"));
              }
              return new AuditEntryDto(
                  -e.id(),
                  e.at(),
                  "admin",
                  e.kind(),
                  hide ? null : e.franchiseId(),
                  null,
                  null,
                  detail);
            })
        .toList();
  }

  /**
   * True while previous squads are still private: before the auction is scheduled, or while the
   * retention window is open. A Fresh auction never opens a window, so its squads stay private
   * until it goes live.
   */
  private boolean squadsPrivate(UUID roomId) {
    AuctionState state = registry.runner(roomId).state();
    if (state.retention() != null) {
      return state.retention().open();
    }
    return state.phase() == Phase.NONE || state.phase() == Phase.SCHEDULED;
  }

  public IntentResultDto bid(UserId caller, UUID roomId, BidRequest request) {
    if (request == null
        || request.intentId() == null
        || request.lot() == null
        || request.amount() == null) {
      throw new AuctionRequestException("body", "intentId, lot and amount are required");
    }
    if (request.lot() < 1 || request.amount() < 1) {
      throw new AuctionRequestException("body", "lot and amount must be positive");
    }
    RoomAccessDto access = port.access(roomId, caller);
    var intent =
        Intent.bid(
            request.intentId(),
            caller.value(),
            access.franchiseId(),
            request.lot(),
            request.amount());
    return AuctionViews.result(await(registry.runner(roomId).intent(intent)), clock.instant());
  }

  /**
   * A Commissioner control. A manager is refused with 403 before anything reaches the runner, so no
   * event is written and nothing is broadcast.
   */
  public IntentResultDto control(UserId caller, UUID roomId, ControlRequest request) {
    if (request == null || request.intentId() == null || request.action() == null) {
      throw new AuctionRequestException("body", "intentId and action are required");
    }
    Control.Action action =
        Control.Action.fromValue(request.action())
            .orElseThrow(() -> new AuctionRequestException("action", "Unknown action"));
    int lot = request.lot() == null ? 0 : request.lot();
    if (lot < 0) {
      throw new AuctionRequestException("lot", "lot must be positive");
    }
    RoomAccessDto access = port.access(roomId, caller);
    if (!access.commissioner()) {
      throw new RoomForbiddenException("Only the Commissioner can do this");
    }
    int seconds = 0;
    if (action == Control.Action.LOT_TIMER) {
      seconds = lotSeconds(request.seconds());
    }
    var control =
        new Control(
            action,
            request.intentId(),
            caller.value(),
            lot,
            request.reason(),
            request.resumeAt(),
            seconds);
    return AuctionViews.result(await(registry.runner(roomId).control(control)), clock.instant());
  }

  /** The lot timer a control asks for, refused with 400 when missing or outside 5 to 30. */
  private static int lotSeconds(Integer seconds) {
    if (seconds == null
        || seconds < RoomConfigDto.MIN_LOT_SECONDS
        || seconds > RoomConfigDto.MAX_LOT_SECONDS) {
      throw new AuctionRequestException("seconds", "Must be 5 to 30 seconds");
    }
    return seconds;
  }

  /**
   * The summary of an ended auction for any member: each franchise's squad, spend, purse left and
   * unmet minimums, and whether the Commissioner may still fix flags. Refused with 409 {@code
   * not_ended} before the auction has ended.
   */
  public SummaryDto summary(UserId caller, UUID roomId) {
    RoomAccessDto access = port.access(roomId, caller);
    AuctionState state = registry.runner(roomId).state();
    if (state.phase() != Phase.ENDED) {
      throw new AuctionConflictException(Reason.NOT_ENDED, "The auction has not ended");
    }
    return SummaryViews.summary(state, !seasonStarted(access));
  }

  /**
   * True once the room's season is under way: the room has moved to season live or completed, or a
   * match already has points. From then on an assign would credit a player with points scored
   * before the player joined, so the summary fixes are closed.
   */
  private boolean seasonStarted(RoomAccessDto access) {
    return access.state() == RoomState.SEASON_LIVE
        || access.state() == RoomState.COMPLETED
        || season.started(access.roomId());
  }

  /**
   * Assigns an unsold player at base price to a flagged franchise. Commissioner only: a manager is
   * refused with 403 before anything reaches the runner.
   */
  public IntentResultDto assign(UserId caller, UUID roomId, FixRequest request) {
    if (request == null
        || request.intentId() == null
        || request.franchiseId() == null
        || request.lot() == null) {
      throw new AuctionRequestException("body", "intentId, franchiseId and lot are required");
    }
    if (request.lot() < 1) {
      throw new AuctionRequestException("lot", "lot must be positive");
    }
    return fix(caller, roomId, Fix.Action.ASSIGN, request, request.lot());
  }

  /** Waives a flagged franchise's minimum with a reason. Commissioner only. */
  public IntentResultDto waive(UserId caller, UUID roomId, FixRequest request) {
    if (request == null || request.intentId() == null || request.franchiseId() == null) {
      throw new AuctionRequestException("body", "intentId and franchiseId are required");
    }
    return fix(caller, roomId, Fix.Action.WAIVE, request, 0);
  }

  private IntentResultDto fix(
      UserId caller, UUID roomId, Fix.Action action, FixRequest request, int lot) {
    RoomAccessDto access = port.access(roomId, caller);
    if (!access.commissioner()) {
      throw new RoomForbiddenException("Only the Commissioner can do this");
    }
    if (seasonStarted(access)) {
      throw new AuctionConflictException(
          Reason.SEASON_STARTED, "The season has started, so flags can no longer be fixed");
    }
    var fix =
        new Fix(
            action,
            request.intentId(),
            caller.value(),
            request.franchiseId(),
            lot,
            request.reason());
    return AuctionViews.result(await(registry.runner(roomId).fix(fix)), clock.instant());
  }

  /** A franchise's retention picks; only a franchise owner may send them. */
  public IntentResultDto retention(UserId caller, UUID roomId, RetentionRequest request) {
    if (request == null || request.intentId() == null || request.players() == null) {
      throw new AuctionRequestException("body", "intentId and players are required");
    }
    if (request.players().stream().anyMatch(java.util.Objects::isNull)) {
      throw new AuctionRequestException("players", "player ids must not be null");
    }
    if (request.players().size() > PreviousSquadService.SQUAD_MAX) {
      throw new AuctionRequestException(
          "players", "At most " + PreviousSquadService.SQUAD_MAX + " player ids");
    }
    RoomAccessDto access = port.access(roomId, caller);
    var picks =
        new RetentionPicks(
            request.intentId(), caller.value(), access.franchiseId(), request.players());
    return AuctionViews.result(await(registry.runner(roomId).retention(picks)), clock.instant());
  }

  /** A right-to-match decision by the caller's franchise. */
  public IntentResultDto rtm(UserId caller, UUID roomId, RtmRequest request) {
    if (request == null
        || request.intentId() == null
        || request.lot() == null
        || request.action() == null) {
      throw new AuctionRequestException("body", "intentId, lot and action are required");
    }
    Intent.Kind kind =
        Intent.Kind.fromRtmAction(request.action())
            .orElseThrow(() -> new AuctionRequestException("action", "Unknown action"));
    if (request.lot() < 1) {
      throw new AuctionRequestException("lot", "lot must be positive");
    }
    if (kind == Intent.Kind.RTM_RAISE && (request.amount() == null || request.amount() < 1)) {
      throw new AuctionRequestException("amount", "A raise needs a positive amount");
    }
    RoomAccessDto access = port.access(roomId, caller);
    var intent =
        Intent.rtm(
            kind,
            request.intentId(),
            caller.value(),
            access.franchiseId(),
            request.lot(),
            request.amount() == null ? 0 : request.amount());
    return AuctionViews.result(await(registry.runner(roomId).intent(intent)), clock.instant());
  }

  /** A franchise's accelerated-round picks; only a franchise owner may send them. */
  public IntentResultDto picks(UserId caller, UUID roomId, PicksRequest request) {
    if (request == null || request.intentId() == null || request.lots() == null) {
      throw new AuctionRequestException("body", "intentId and lots are required");
    }
    if (request.lots().stream().anyMatch(l -> l == null || l < 1)) {
      throw new AuctionRequestException("lots", "lot numbers must be positive");
    }
    RoomAccessDto access = port.access(roomId, caller);
    var picks = new Picks(request.intentId(), caller.value(), access.franchiseId(), request.lots());
    return AuctionViews.result(await(registry.runner(roomId).picks(picks)), clock.instant());
  }

  public IntentResultDto pass(UserId caller, UUID roomId, PassRequest request) {
    if (request == null || request.intentId() == null || request.lot() == null) {
      throw new AuctionRequestException("body", "intentId and lot are required");
    }
    if (request.lot() < 1) {
      throw new AuctionRequestException("body", "lot must be positive");
    }
    RoomAccessDto access = port.access(roomId, caller);
    var intent =
        Intent.pass(request.intentId(), caller.value(), access.franchiseId(), request.lot());
    return AuctionViews.result(await(registry.runner(roomId).intent(intent)), clock.instant());
  }

  /**
   * Marks the caller's franchise ready or not ready in the lobby. Only a franchise may, and only
   * while the auction is scheduled. The answer is the presence the lobby now shows, also sent on
   * the presence topic.
   */
  public PresenceDto ready(UserId caller, UUID roomId, ReadyRequest request) {
    if (request == null || request.ready() == null) {
      throw new AuctionRequestException("ready", "ready is required");
    }
    RoomAccessDto access = port.access(roomId, caller);
    await(
        registry
            .runner(roomId)
            .ready(
                access.franchiseId(),
                request.ready(),
                room ->
                    broadcaster.presence(room, presence.connected(room), readiness.ready(room))));
    return new PresenceDto(
        List.copyOf(presence.connected(roomId)), List.copyOf(readiness.ready(roomId)));
  }

  /** A single-use ticket to open the socket without a session cookie. Members only. */
  public TicketDto ticket(UserId caller, UUID roomId) {
    port.access(roomId, caller);
    return tickets.issue(caller);
  }

  private <T> T await(CompletableFuture<T> future) {
    try {
      return future.get(props.intentTimeout().toMillis(), TimeUnit.MILLISECONDS);
    } catch (ExecutionException e) {
      Throwable cause = e.getCause();
      if (cause instanceof RuntimeException runtime) {
        throw runtime;
      }
      if (cause instanceof Error error) {
        throw error;
      }
      throw new IllegalStateException(cause);
    } catch (TimeoutException e) {
      throw new AuctionBusyException(e);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new AuctionBusyException(e);
    }
  }
}
