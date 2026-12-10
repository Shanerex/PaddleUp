package com.paddleup.auction.service;

import com.paddleup.auction.dto.UpcomingLotDto;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Lot;
import com.paddleup.auction.model.Phase;
import java.util.ArrayList;
import java.util.List;

/**
 * The lots a manager can see coming up (upcoming-lots AC-1): the play queue in order, cut after the
 * last lot of the set that follows the current one. Re-opened lots (always at the queue head) are
 * listed first and play no part in working out the current and next sets. Built from the server's
 * queue on every state read, so a skip, a re-open or a restart needs no bookkeeping. Managers may
 * see set order; the advisor never does (FR-123), so nothing in the advisor module reads this.
 */
final class UpcomingLots {

  /** {@code lastSet} is true when no set follows the last one listed; false with no list. */
  record View(List<UpcomingLotDto> lots, boolean lastSet) {}

  private static final View NONE = new View(List.of(), false);

  private UpcomingLots() {}

  /** Empty in the accelerated round and outside a live main round. */
  static View of(AuctionState s) {
    boolean live =
        s.phase() == Phase.LIVE
            || s.phase() == Phase.PAUSED
            || s.phase() == Phase.ADJOURNED
            || s.phase() == Phase.RESUME_LOBBY;
    if (!live || !AuctionState.MAIN.equals(s.round())) {
      return NONE;
    }
    List<Integer> queue = List.copyOf(s.queue());
    int lead = leadingReopened(s, queue);
    List<UpcomingLotDto> out = new ArrayList<>();
    for (int no : queue.subList(0, lead)) {
      out.add(row(s.lots().get(no - 1), true));
    }
    // The current and next sets come from the rest of the queue, never from a re-opened lot.
    List<Integer> rest = queue.subList(lead, queue.size());
    // When the open (or just-closed) lot is itself a re-open, the current set is the one the
    // auction was in before it opened: the first non-re-opened lot still queued, as before lot 1.
    Lot open = s.lot();
    String current = open != null && !reopened(s, open.no(), queue) ? open.set() : null;
    String next = null;
    boolean cut = false;
    for (int no : rest) {
      Lot lot = s.lots().get(no - 1);
      if (current == null) {
        current = lot.set();
      }
      if (!lot.set().equals(current)) {
        if (next == null) {
          next = lot.set();
        } else if (!lot.set().equals(next)) {
          cut = true;
          break;
        }
      }
      out.add(row(lot, false));
    }
    return new View(List.copyOf(out), !cut);
  }

  private static UpcomingLotDto row(Lot lot, boolean reopened) {
    return new UpcomingLotDto(
        lot.no(), lot.role(), lot.name(), lot.tags(), lot.set(), lot.basePrice(), reopened);
  }

  /**
   * How many lots at the head of the queue are re-opened ones (they always go first). A lot is
   * re-opened when its card was already numbered earlier, or when it is numbered above a lot that
   * plays after it (main-round lots are queued in number order).
   */
  private static int leadingReopened(AuctionState s, List<Integer> queue) {
    int n = 0;
    while (n < queue.size() && reopened(s, queue, n)) {
      n++;
    }
    return n;
  }

  private static boolean reopened(AuctionState s, List<Integer> queue, int at) {
    return reopened(s, queue.get(at), queue.subList(at + 1, queue.size()));
  }

  private static boolean reopened(AuctionState s, int no, List<Integer> playsAfter) {
    for (int later : playsAfter) {
      if (later < no) {
        return true;
      }
    }
    var player = s.lots().get(no - 1).playerId();
    for (int i = 0; i < no - 1; i++) {
      if (s.lots().get(i).playerId().equals(player)) {
        return true;
      }
    }
    return false;
  }
}
