package com.paddleup.auction.service;

import com.paddleup.auction.model.AuctionEvent;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Events;
import com.paddleup.auction.model.Lot;
import com.paddleup.auction.model.RetentionSnapshot;
import com.paddleup.auction.model.Step;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A Continue room for rule tests. Franchise A held PC1, PU1 and PC2 last season, B held PB1 and C
 * is new. Tags are the invented "cap" and "unc" (limits 2 and 1, three retentions in all).
 */
final class RetentionFixtures {

  static final Instant T0 = Instant.parse("2030-01-01T10:00:00Z");
  static final UUID ROOM = UUID.randomUUID();
  static final UUID A = UUID.randomUUID();
  static final UUID B = UUID.randomUUID();
  static final UUID C = UUID.randomUUID();
  static final UUID USER_A = UUID.randomUUID();
  static final UUID USER_B = UUID.randomUUID();
  static final UUID USER_C = UUID.randomUUID();
  static final UUID PC1 = UUID.randomUUID();
  static final UUID PU1 = UUID.randomUUID();
  static final UUID PC2 = UUID.randomUUID();
  static final UUID PB1 = UUID.randomUUID();
  static final UUID X1 = UUID.randomUUID();
  static final UUID X2 = UUID.randomUUID();
  static final List<BidGuard> GUARDS = List.of(new PurseGuard());

  private RetentionFixtures() {}

  static final Map<UUID, List<String>> TAGS =
      Map.of(
          PC1, List.of("cap"),
          PU1, List.of("unc"),
          PC2, List.of("cap"),
          PB1, List.of("cap"),
          X1, List.of(),
          X2, List.of());

  static Map<UUID, Lot> catalog() {
    var catalog = new LinkedHashMap<UUID, Lot>();
    int i = 0;
    for (UUID id : List.of(PC1, PU1, PC2, PB1, X1, X2)) {
      catalog.put(id, new Lot(0, id, "P" + i, "Chile", "r1", TAGS.get(id), "S", i, 20));
      i++;
    }
    return catalog;
  }

  static RetentionSnapshot snapshot(boolean custom) {
    return new RetentionSnapshot(
        3,
        Map.of("cap", 2, "unc", 1),
        custom ? "custom" : "slab",
        List.of(
            new RetentionSnapshot.Slab("cap", List.of(50L, 40L)),
            new RetentionSnapshot.Slab("unc", List.of(10L))),
        1000,
        List.of(
            player(PC1, A, "PC1", custom ? 70L : null),
            player(PU1, A, "PU1", custom ? 30L : null),
            player(PC2, A, "PC2", custom ? 20L : null),
            player(PB1, B, "PB1", custom ? 60L : null)));
  }

  private static RetentionSnapshot.Player player(UUID id, UUID franchise, String name, Long cost) {
    return new RetentionSnapshot.Player(id, franchise, name, "Chile", "r1", TAGS.get(id), cost);
  }

  /** The window open, nothing saved yet. Close at T0 + 1 h, start at T0 + 2 h. */
  static AuctionState windowOpen() {
    return AuctionReducer.replay(
        AuctionState.initial(ROOM, catalog()),
        List.of(
            Events.scheduledContinue(
                1, T0, USER_A, T0.plusSeconds(7200), T0.plusSeconds(3600), snapshot(false))));
  }

  /** The window closed with A keeping PC1 and PU1 (cost 60), as the runner would apply it. */
  static AuctionState windowClosed() {
    AuctionState open =
        AuctionReducer.apply(
            windowOpen(),
            Events.retentionSaved(2, T0, A, USER_A, UUID.randomUUID(), List.of(PC1, PU1)));
    List<AuctionEvent> closed =
        RetentionPlay.close(
            open, T0.plusSeconds(3600), null, null, kept -> java.util.Optional.empty());
    return AuctionReducer.replay(open, closed);
  }

  /**
   * Live after the window: lots 1 to 4 are PC2, PB1, X1, X2 (PC1 and PU1 are lots 5 and 6, kept by
   * A). {@code cardsA} and {@code cappedUsedA} override A's cards and capped retentions, {@code
   * purseA} its purse; lot 1 is open with a 20 s deadline.
   */
  static AuctionState live(long purseA, int cardsA, int cappedUsedA) {
    return live(purseA, cardsA, cappedUsedA, 2);
  }

  /** As {@link #live(long, int, int)} with the "cap" tag limited to {@code capLimit}. */
  static AuctionState live(long purseA, int cardsA, int cappedUsedA, int capLimit) {
    AuctionState closed = windowClosed();
    long seq = closed.lastSeq() + 1;
    Map<String, Object> rtm = new LinkedHashMap<>();
    rtm.put("invokeSeconds", 30);
    rtm.put("raiseSeconds", 20);
    rtm.put("matchSeconds", 30);
    rtm.put("cards", Map.of(A.toString(), cardsA, B.toString(), 3));
    rtm.put("tagUsed", Map.of(A.toString(), Map.of("cap", cappedUsedA, "unc", 1)));
    rtm.put("tagLimits", Map.of("cap", capLimit, "unc", 1));
    rtm.put("prevFranchise", Map.of(PC2.toString(), A.toString(), PB1.toString(), B.toString()));
    Map<String, Object> extra = new LinkedHashMap<>();
    extra.put(
        "retained",
        List.of(
            Map.of("franchise", A.toString(), "player", PC1.toString(), "price", 50),
            Map.of("franchise", A.toString(), "player", PU1.toString(), "price", 10)));
    extra.put("rtm", rtm);
    List<UUID> order = new ArrayList<>(List.of(PC2, PB1, X1, X2));
    var started =
        Events.auctionStarted(
            seq,
            T0.plusSeconds(7200),
            List.of(new Step(0, 5), new Step(100, 10)),
            20,
            10,
            5,
            Map.of(A, purseA, B, 1000L, C, 1000L),
            order,
            null,
            extra);
    return AuctionReducer.replay(
        closed,
        List.of(started, Events.lotOpened(seq + 1, T0.plusSeconds(7200), 1, T0.plusSeconds(7220))));
  }

  /** Lot 1 (PC2, from A's previous squad) won by B at {@code amount}, ready to hammer. */
  static AuctionState wonByB(AuctionState live, long amount) {
    return AuctionReducer.apply(
        live,
        Events.bidAccepted(
            live.lastSeq() + 1,
            T0.plusSeconds(7203),
            1,
            B,
            USER_B,
            UUID.randomUUID(),
            amount,
            T0.plusSeconds(7213)));
  }
}
