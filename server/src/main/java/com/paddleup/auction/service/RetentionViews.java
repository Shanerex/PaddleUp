package com.paddleup.auction.service;

import com.paddleup.auction.dto.CardsDto;
import com.paddleup.auction.dto.RetentionDto;
import com.paddleup.auction.dto.RtmDto;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Retained;
import com.paddleup.auction.model.RetentionSnapshot;
import com.paddleup.auction.model.RetentionWindow;
import com.paddleup.auction.util.Ladder;
import com.paddleup.auction.util.RetentionRules;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The retention window and the right-to-match offer as the viewer may see them. Every number comes
 * from {@link RetentionRules} on the state, so no client does the arithmetic. A franchise's picks
 * are private to it and the Commissioner until the window closes; the short-pool warning is the
 * Commissioner's alone.
 */
final class RetentionViews {

  private RetentionViews() {}

  static String mode(AuctionState s) {
    return s.retention() == null ? "fresh" : "continue";
  }

  static RetentionDto retention(AuctionState s, UUID viewer, boolean commissioner) {
    RetentionWindow w = s.retention();
    if (w == null) {
      return null;
    }
    RetentionSnapshot snap = w.snapshot();
    boolean open = w.open();
    boolean seeAll = commissioner || !open;
    List<RetentionDto.RetentionPlayer> players = new ArrayList<>();
    for (RetentionSnapshot.Player p : snap.players()) {
      if (seeAll || p.franchiseId().equals(viewer)) {
        players.add(
            new RetentionDto.RetentionPlayer(
                p.id(), p.franchiseId(), p.name(), p.country(), p.role(), p.tags(), cost(w, p)));
      }
    }
    List<RetentionDto.RetentionSummary> all = null;
    if (seeAll) {
      all = new ArrayList<>();
      for (UUID f : snap.franchises()) {
        all.add(summary(w, f));
      }
    }
    return new RetentionDto(
        "continue",
        open ? "open" : "closed",
        w.closeAt(),
        snap.costMode(),
        players,
        viewer == null ? null : summary(w, viewer),
        all,
        commissioner ? w.poolShort() : null);
  }

  /** The player ids a franchise keeps (while open) or kept (once closed). */
  private static List<UUID> picks(RetentionWindow w, UUID franchise) {
    if (w.open()) {
      return w.picks().getOrDefault(franchise, List.of());
    }
    return w.applied().getOrDefault(franchise, List.<Retained>of()).stream()
        .map(Retained::playerId)
        .toList();
  }

  private static RetentionDto.RetentionSummary summary(RetentionWindow w, UUID franchise) {
    List<UUID> picks = picks(w, franchise);
    RetentionRules.Summary s = RetentionRules.summary(w.snapshot(), franchise, picks);
    return new RetentionDto.RetentionSummary(
        franchise,
        s.hasPrevious(),
        s.maxRetentions(),
        s.used(),
        s.tags().stream()
            .map(t -> new RetentionDto.RetentionTagUse(t.tag(), t.used(), t.limit()))
            .toList(),
        s.cost(),
        s.purseAfter(),
        s.cards(),
        picks);
  }

  /**
   * What keeping the player costs: its cost if picked, else its cost as the franchise's next pick.
   */
  private static Long cost(RetentionWindow w, RetentionSnapshot.Player p) {
    List<UUID> picks = new ArrayList<>(picks(w, p.franchiseId()));
    int at = picks.indexOf(p.id());
    if (at < 0) {
      picks.add(p.id());
      at = picks.size() - 1;
    }
    return RetentionRules.price(w.snapshot(), picks, at).orElse(null);
  }

  /** Each franchise's right-to-match cards: frozen at go-live, or from the closed window. */
  static List<CardsDto> cards(AuctionState s) {
    if (s.rtmSetup() != null) {
      return s.rtmSetup().cards().entrySet().stream()
          .map(e -> new CardsDto(e.getKey(), e.getValue()))
          .toList();
    }
    RetentionWindow w = s.retention();
    if (w != null && !w.open()) {
      return w.cards().entrySet().stream()
          .map(e -> new CardsDto(e.getKey(), e.getValue()))
          .toList();
    }
    return List.of();
  }

  static RtmDto rtm(AuctionState s) {
    if (s.rtm() == null || s.lot() == null || s.rtmSetup() == null) {
      return null;
    }
    return new RtmDto(
        s.rtm().step(),
        s.rtm().rtmFranchise(),
        s.leader(),
        s.rtm().offered(),
        s.currentBid(),
        Ladder.required(s.ladder(), s.lot().basePrice(), s.currentBid()),
        RtmRules.stepSeconds(s));
  }
}
