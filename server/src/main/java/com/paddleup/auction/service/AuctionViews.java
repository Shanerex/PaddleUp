package com.paddleup.auction.service;

import com.paddleup.auction.dto.AuctionConfigDto;
import com.paddleup.auction.dto.AuctionEventDto;
import com.paddleup.auction.dto.AuctionStateDto;
import com.paddleup.auction.dto.BidLockDto;
import com.paddleup.auction.dto.IntentResultDto;
import com.paddleup.auction.dto.LastResultDto;
import com.paddleup.auction.dto.LotDto;
import com.paddleup.auction.dto.PickCountDto;
import com.paddleup.auction.dto.SquadEntryDto;
import com.paddleup.auction.dto.StandingDto;
import com.paddleup.auction.dto.StepDto;
import com.paddleup.auction.model.AccelSlot;
import com.paddleup.auction.model.AuctionEvent;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.EventKind;
import com.paddleup.auction.model.Lot;
import com.paddleup.auction.model.Outcome;
import com.paddleup.auction.model.Phase;
import com.paddleup.auction.util.Ladder;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Turns model types into the dtos that leave the module. */
final class AuctionViews {

  private AuctionViews() {}

  static LotDto lot(Lot l) {
    return l == null
        ? null
        : new LotDto(
            l.no(),
            l.playerId(),
            l.name(),
            l.country(),
            l.role(),
            l.tags(),
            l.set(),
            l.position(),
            l.basePrice(),
            l.stats());
  }

  static AuctionStateDto state(
      AuctionState s,
      Instant serverNow,
      Collection<UUID> connected,
      Collection<UUID> ready,
      List<BidLockDto> bidLimits,
      UUID viewerFranchise,
      boolean commissioner,
      Duration resumeLobby) {
    boolean started = s.phase() != Phase.NONE && s.phase() != Phase.SCHEDULED;
    AuctionConfigDto config =
        started
            ? new AuctionConfigDto(
                s.lotSeconds(),
                s.openLotSeconds(),
                s.gapSeconds(),
                s.ladder().stream().map(x -> new StepDto(x.from(), x.step())).toList(),
                s.queue().isEmpty() ? null : s.queue().getFirst())
            : null;
    List<StandingDto> standings =
        s.purses().entrySet().stream()
            .map(
                e ->
                    new StandingDto(
                        e.getKey(),
                        e.getValue(),
                        s.squads().getOrDefault(e.getKey(), List.of()).stream()
                            .map(
                                x ->
                                    new SquadEntryDto(
                                        x.lot(), x.playerId(), x.price(), x.retained()))
                            .toList()))
            .toList();
    AccelSlot slot = s.lot() == null ? null : s.accel().get(s.lot().no());
    UpcomingLots.View upcoming = UpcomingLots.of(s);
    return new AuctionStateDto(
        s.phase().value(),
        s.startsAt(),
        s.startRefusal(),
        serverNow,
        s.lastSeq(),
        config,
        s.lots().size() - retainedCount(s),
        lot(s.lot()),
        s.lotOpen(),
        s.currentBid(),
        s.leader(),
        s.deadline(),
        List.copyOf(s.passedBy()),
        standings,
        s.unsold(),
        s.nextOpenAt(),
        s.lastResult() == null
            ? null
            : new LastResultDto(
                s.lastResult().lot(),
                s.lastResult().sold(),
                s.lastResult().franchiseId(),
                s.lastResult().amount(),
                lot(s.lots().get(s.lastResult().lot() - 1))),
        lot(s.nextLot()),
        List.copyOf(connected),
        s.phase() == Phase.SCHEDULED ? List.copyOf(ready) : List.of(),
        nextBid(s),
        bidLimits,
        s.heldMs(),
        s.resumeAt(),
        s.liveAt(),
        s.round(),
        s.unsold().stream().map(no -> lot(s.lots().get(no - 1))).toList(),
        ControlRules.pickCounts(s).entrySet().stream()
            .map(e -> new PickCountDto(e.getKey(), e.getValue()))
            .toList(),
        s.picks().getOrDefault(viewerFranchise, List.of()),
        viewerFranchise != null && s.purses().containsKey(viewerFranchise)
            ? ControlRules.openSlots(s, viewerFranchise)
            : null,
        waiting(s),
        slot == null ? null : slot.position(),
        s.accelSize() > 0 ? s.accelSize() : null,
        slot == null ? null : slot.picks(),
        lobbySeconds(resumeLobby),
        s.lotsClosed(),
        RetentionViews.mode(s),
        RetentionViews.retention(s, viewerFranchise, commissioner),
        RetentionViews.rtm(s),
        RetentionViews.cards(s),
        upcoming.lots(),
        upcoming.lastSet());
  }

  /** Players kept before the auction: their lots are numbered after the ones that are played. */
  private static int retainedCount(AuctionState s) {
    return (int)
        s.squads().values().stream().flatMap(List::stream).filter(x -> x.retained()).count();
  }

  /** Whole seconds, rounded up, so a lobby shorter than a second never reads as 0 seconds. */
  static long lobbySeconds(Duration lobby) {
    return lobby.plusMillis(999).toSeconds();
  }

  /**
   * The franchises the accelerated round still waits for: those that have open slots to fill and
   * have not sent picks. A franchise that cannot pick (no open slots) is not waited for.
   */
  private static List<UUID> waiting(AuctionState s) {
    if (s.phase() != Phase.NOMINATING) {
      return List.of();
    }
    return s.purses().keySet().stream()
        .filter(f -> !s.picks().containsKey(f) && ControlRules.openSlots(s, f) > 0)
        .toList();
  }

  /** The only amount the next bid may have, or null when no lot is open. */
  static Long nextBid(AuctionState s) {
    Lot lot = s.lot();
    return s.phase() == Phase.LIVE && s.lotOpen() && lot != null
        ? Ladder.required(s.ladder(), lot.basePrice(), s.currentBid())
        : null;
  }

  /**
   * An event as members see it. A lot_opened event also carries the lot's card, so a client needs
   * nothing else to show the lot. {@code state} is any state at or after the event. A franchise's
   * picks are private: only the viewer who is that franchise sees the lot list ({@code
   * viewerFranchise} is null for a broadcast to the whole room, which never carries it); the stored
   * event keeps the lots for replay. While the retention window is open, a retention_saved event
   * also drops its franchise for everyone but that franchise and the Commissioner, since only a
   * franchise with a previous squad can save picks.
   */
  static AuctionEventDto event(
      AuctionEvent e, AuctionState state, Instant serverNow, UUID viewerFranchise) {
    return event(e, state, serverNow, viewerFranchise, false);
  }

  static AuctionEventDto event(
      AuctionEvent e,
      AuctionState state,
      Instant serverNow,
      UUID viewerFranchise,
      boolean commissioner) {
    Map<String, Object> payload = e.payload();
    boolean opened =
        e.kind() == EventKind.LOT_OPENED && e.lot() != null && e.lot() <= state.lots().size();
    if (opened) {
      Lot card = state.lots().get(e.lot() - 1);
      payload = new LinkedHashMap<>(payload);
      payload.put("card", lot(card));
      payload.put("nextBid", Ladder.first(card.basePrice()));
    } else if (e.kind() == EventKind.BID_ACCEPTED) {
      payload = new LinkedHashMap<>(payload);
      payload.put("nextBid", Ladder.next(state.ladder(), e.number("amount")));
    } else if (e.kind() == EventKind.SCHEDULED && payload.containsKey("snapshot")) {
      // Previous squads, costs and purse stay private until the window closes; the full state
      // shows them to the right viewers, so no client needs them from the event.
      payload = new LinkedHashMap<>(payload);
      payload.remove("snapshot");
    } else if ((e.kind() == EventKind.PICKS_SUBMITTED || e.kind() == EventKind.RETENTION_SAVED)
        && !isOwn(e, viewerFranchise)) {
      payload = Map.of();
    } else if (e.kind() == EventKind.POOL_SHORT && !commissioner) {
      // The short-pool warning is the Commissioner's (retention R-17).
      payload = Map.of();
    }
    UUID franchise =
        hidesFranchise(e, state, viewerFranchise, commissioner) ? null : e.franchiseId();
    return new AuctionEventDto(
        e.seq(), e.at(), e.kind().value(), franchise, e.lot(), payload, serverNow);
  }

  /**
   * True when a viewer must not learn which franchise a retention_saved event belongs to: the
   * window is still open and the viewer is neither that franchise nor the Commissioner.
   */
  static boolean hidesFranchise(
      AuctionEvent e, AuctionState state, UUID viewerFranchise, boolean commissioner) {
    return e.kind() == EventKind.RETENTION_SAVED
        && state.retentionOpen()
        && !commissioner
        && !isOwn(e, viewerFranchise);
  }

  /** True when the viewer is the franchise the event belongs to. */
  static boolean isOwn(AuctionEvent e, UUID viewerFranchise) {
    return viewerFranchise != null && viewerFranchise.equals(e.franchiseId());
  }

  static IntentResultDto result(Outcome o, Instant serverNow) {
    return new IntentResultDto(
        o.accepted() ? "accepted" : "rejected",
        o.reason(),
        o.seq(),
        o.lot(),
        o.amount(),
        o.deadline(),
        o.nextBid(),
        serverNow);
  }
}
