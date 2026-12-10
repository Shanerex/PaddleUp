package com.paddleup.auction.service;

import com.paddleup.auction.dto.UpcomingLotDto;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Lot;
import com.paddleup.auction.model.Phase;
import java.util.ArrayList;
import java.util.List;

/**
 * The lots a manager can see coming up (upcoming-lots AC-1): the play queue in order, cut after the
 * last lot of the set that follows the current one. Built from the server's queue on every state
 * read, so a skip, a re-open (first in the queue) or a restart needs no bookkeeping. Managers may
 * see set order; the advisor never does (FR-123), so nothing in the advisor module reads this.
 */
final class UpcomingLots {

  /** {@code lastSet} is true when no set follows the current one; false when there is no list. */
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
    String current = s.lot() != null ? s.lot().set() : null;
    String next = null;
    List<UpcomingLotDto> out = new ArrayList<>();
    for (int no : s.queue()) {
      Lot lot = s.lots().get(no - 1);
      if (current == null) {
        current = lot.set();
      }
      if (!lot.set().equals(current)) {
        if (next == null) {
          next = lot.set();
        } else if (!lot.set().equals(next)) {
          break;
        }
      }
      out.add(
          new UpcomingLotDto(
              lot.no(), lot.role(), lot.name(), lot.tags(), lot.set(), lot.basePrice()));
    }
    return new View(List.copyOf(out), next == null);
  }
}
