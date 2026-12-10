package com.paddleup.auction.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.auction.dto.UpcomingLotDto;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Lot;
import com.paddleup.auction.model.Phase;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** AC-1, AC-2: the upcoming list is built from the live queue. */
class UpcomingLotsTest {

  /** Lots 1-3 in set A, 4-6 in set B, 7-8 in set C. */
  private static List<Lot> lots() {
    var lots = new ArrayList<Lot>();
    String[] sets = {"A", "A", "A", "B", "B", "B", "C", "C"};
    for (int i = 0; i < sets.length; i++) {
      lots.add(
          new Lot(
              i + 1,
              UUID.randomUUID(),
              "Player " + (i + 1),
              "Chile",
              "r" + (i % 2),
              List.of("t" + i),
              sets[i],
              i,
              10L * (i + 1)));
    }
    return lots;
  }

  private static AuctionState state(
      List<Lot> lots, int current, boolean open, List<Integer> queue) {
    var b = AuctionState.initial(UUID.randomUUID(), java.util.Map.of()).edit();
    b.phase = Phase.LIVE;
    b.lots = lots;
    b.currentLot = current;
    b.lotOpen = open;
    b.queue = new LinkedHashSet<>(queue);
    return b.build();
  }

  private static List<Integer> nos(UpcomingLots.View v) {
    return v.lots().stream().map(UpcomingLotDto::no).toList();
  }

  @Test
  void midSetListsTheRestOfTheSetThenTheWholeNextSetAndStopsThere() {
    var v = UpcomingLots.of(state(lots(), 2, true, List.of(3, 4, 5, 6, 7, 8)));

    assertThat(nos(v)).containsExactly(3, 4, 5, 6);
    assertThat(v.lastSet()).isFalse();
  }

  @Test
  void eachRowCarriesNumberRoleNameTagsSetAndBasePrice() {
    var v = UpcomingLots.of(state(lots(), 2, true, List.of(3, 4, 5, 6, 7, 8)));

    assertThat(v.lots().getFirst())
        .isEqualTo(new UpcomingLotDto(3, "r0", "Player 3", List.of("t2"), "A", 30, false));
  }

  @Test
  void inTheGapAtASetBoundaryTheRestOfTheSetIsEmptyAndTheWholeNextSetFollows() {
    var v = UpcomingLots.of(state(lots(), 3, false, List.of(4, 5, 6, 7, 8)));

    assertThat(nos(v)).containsExactly(4, 5, 6);
    assertThat(v.lots().getFirst().set()).isEqualTo("B");
    assertThat(v.lastSet()).isFalse();
  }

  @Test
  void theLastSetHoldsOnlyTheRestOfThatSetAndSaysSo() {
    var v = UpcomingLots.of(state(lots(), 7, true, List.of(8)));

    assertThat(nos(v)).containsExactly(8);
    assertThat(v.lastSet()).isTrue();
  }

  @Test
  void theLastLotOpenLeavesAnEmptyListInTheLastSet() {
    var v = UpcomingLots.of(state(lots(), 8, true, List.of()));

    assertThat(v.lots()).isEmpty();
    assertThat(v.lastSet()).isTrue();
  }

  @Test
  void aSkippedLotIsGoneFromTheQueueAndSoFromTheList() {
    // lot 2 was skipped: the queue never holds it again.
    var v = UpcomingLots.of(state(lots(), 2, false, List.of(3, 4, 5, 6, 7, 8)));

    assertThat(nos(v)).containsExactly(3, 4, 5, 6);
  }

  @Test
  void aReopenedLotSitsFirstWithItsNewLotNumberAndItsOriginalSet() {
    var lots = new ArrayList<>(lots());
    lots.add(new Lot(9, UUID.randomUUID(), "Player 3", "Chile", "r0", List.of("t2"), "A", 2, 30));
    var v = UpcomingLots.of(state(lots, 3, false, List.of(9, 4, 5, 6, 7, 8)));

    assertThat(nos(v)).containsExactly(9, 4, 5, 6);
    assertThat(v.lots().getFirst().set()).isEqualTo("A");
    assertThat(v.lastSet()).isFalse();
  }

  @Test
  void beforeLotOneOpensTheFirstSetIsTheRestOfTheSet() {
    var v = UpcomingLots.of(state(lots(), 0, false, List.of(1, 2, 3, 4, 5, 6, 7, 8)));

    assertThat(nos(v)).containsExactly(1, 2, 3, 4, 5, 6);
  }

  @Test
  void heldPhasesStillListTheQueue() {
    for (Phase held : List.of(Phase.PAUSED, Phase.ADJOURNED, Phase.RESUME_LOBBY)) {
      var b = state(lots(), 2, false, List.of(3, 4, 5, 6, 7, 8)).edit();
      b.phase = held;

      assertThat(nos(UpcomingLots.of(b.build()))).containsExactly(3, 4, 5, 6);
    }
  }

  @Test
  void theAcceleratedRoundHasNoList() {
    var b = state(lots(), 8, true, List.of(2, 3)).edit();
    b.round = AuctionState.ACCELERATED;

    var v = UpcomingLots.of(b.build());

    assertThat(v.lots()).isEmpty();
    assertThat(v.lastSet()).isFalse();
  }

  @Test
  void outsideALiveMainRoundThereIsNoList() {
    for (Phase p :
        List.of(Phase.NONE, Phase.SCHEDULED, Phase.MAIN_DONE, Phase.NOMINATING, Phase.ENDED)) {
      var b = state(lots(), 2, false, List.of(3, 4, 5, 6)).edit();
      b.phase = p;

      var v = UpcomingLots.of(b.build());

      assertThat(v.lots()).as(p.name()).isEmpty();
      assertThat(v.lastSet()).as(p.name()).isFalse();
    }
  }

  /** Sets A=1-2, B=3-4, C=5-6, each lot its own player. */
  private static List<Lot> sixLots() {
    var lots = new ArrayList<Lot>();
    String[] sets = {"A", "A", "B", "B", "C", "C"};
    for (int i = 0; i < sets.length; i++) {
      lots.add(
          new Lot(i + 1, UUID.randomUUID(), "P" + (i + 1), "x", "r", List.of(), sets[i], i, 10));
    }
    return lots;
  }

  private static Lot again(Lot of, int no) {
    return new Lot(
        no, of.playerId(), of.name(), "x", of.role(), List.of(), of.set(), of.position(), 10);
  }

  @Test
  void reopeningALotFromAnEarlierSetKeepsTheRestOfTheCurrentAndNextSet() {
    var lots = new ArrayList<>(sixLots());
    lots.add(again(lots.get(0), 7));

    var v = UpcomingLots.of(state(lots, 3, true, List.of(7, 4, 5, 6)));

    assertThat(nos(v)).containsExactly(7, 4, 5, 6);
    assertThat(v.lots().getFirst().set()).isEqualTo("A");
    assertThat(v.lots().stream().map(UpcomingLotDto::reopened))
        .containsExactly(true, false, false, false);
    assertThat(v.lastSet()).isTrue();
  }

  @Test
  void aReopenedLotIsRecognisedByItsCardWhenItsNumberIsNotAboveTheRest() {
    // Nothing but the re-opened lot is left: no later lot to compare numbers with.
    var lots = new ArrayList<>(sixLots());
    lots.add(again(lots.get(0), 7));

    var v = UpcomingLots.of(state(lots, 6, false, List.of(7)));

    assertThat(nos(v)).containsExactly(7);
    assertThat(v.lastSet()).isTrue();
  }

  @Test
  void severalReopenedLotsAllSitAheadOfTheList() {
    var lots = new ArrayList<>(sixLots());
    lots.add(again(lots.get(0), 7));
    lots.add(again(lots.get(1), 8));

    var v = UpcomingLots.of(state(lots, 3, true, List.of(8, 7, 4, 5, 6)));

    assertThat(nos(v)).containsExactly(8, 7, 4, 5, 6);
  }

  @Test
  void reopeningWhileInTheLastSetStillSaysNoSetFollows() {
    var lots = new ArrayList<>(sixLots());
    lots.add(again(lots.get(0), 7));

    var v = UpcomingLots.of(state(lots, 5, true, List.of(7, 6)));

    assertThat(nos(v)).containsExactly(7, 6);
    assertThat(v.lastSet()).isTrue();
  }

  @Test
  void inTheGapJustBeforeTheFinalSetTheFinalSetIsListedAndItIsTheLastSet() {
    var v = UpcomingLots.of(state(sixLots(), 4, false, List.of(5, 6)));

    assertThat(nos(v)).containsExactly(5, 6);
    assertThat(v.lastSet()).isTrue();
  }

  @Test
  void aSetFollowingTheListedNextSetMeansItIsNotTheLastSet() {
    var v = UpcomingLots.of(state(sixLots(), 1, true, List.of(2, 3, 4, 5, 6)));

    assertThat(nos(v)).containsExactly(2, 3, 4);
    assertThat(v.lastSet()).isFalse();
  }

  @Test
  void anOpenReopenedLotLeavesTheViewAsItWasJustBeforeItOpenedMinusThatLot() {
    // Lot 3 (set B) played, lot 7 (a re-open of lot 1, set A) is now open, 4-6 still queued.
    var lots = new ArrayList<>(sixLots());
    lots.add(again(lots.get(0), 7));

    var v = UpcomingLots.of(state(lots, 7, true, List.of(4, 5, 6)));

    assertThat(nos(v)).containsExactly(4, 5, 6);
    assertThat(v.lastSet()).isTrue();
  }

  @Test
  void anOpenReopenedLotWithOnlyTheLastSetQueuedHasNoNextSet() {
    var lots = new ArrayList<>(sixLots());
    lots.add(again(lots.get(0), 7));

    var v = UpcomingLots.of(state(lots, 7, true, List.of(5, 6)));

    assertThat(nos(v)).containsExactly(5, 6);
    assertThat(v.lastSet()).isTrue();
  }

  @Test
  void anOpenReopenedLotBeforeASetBoundaryKeepsTheNextSetWhole() {
    // Lot 2 (end of set A) played, lot 7 open: the view was the whole of B and C minus nothing.
    var lots = new ArrayList<>(sixLots());
    lots.add(again(lots.get(0), 7));

    var v = UpcomingLots.of(state(lots, 7, true, List.of(3, 4, 5, 6)));

    assertThat(nos(v)).containsExactly(3, 4, 5, 6);
    assertThat(v.lastSet()).isTrue();
  }

  @Test
  void theGapRightAfterAReopenedLotClosesIsTheSameView() {
    var lots = new ArrayList<>(sixLots());
    lots.add(again(lots.get(0), 7));

    var v = UpcomingLots.of(state(lots, 7, false, List.of(4, 5, 6)));

    assertThat(nos(v)).containsExactly(4, 5, 6);
    assertThat(v.lastSet()).isTrue();
  }

  @Test
  void severalReopensQueuedBehindAnOpenReopenedLotStillSitFirst() {
    var lots = new ArrayList<>(sixLots());
    lots.add(again(lots.get(0), 7));
    lots.add(again(lots.get(1), 8));

    var v = UpcomingLots.of(state(lots, 7, true, List.of(8, 4, 5, 6)));

    assertThat(nos(v)).containsExactly(8, 4, 5, 6);
    assertThat(v.lots().stream().map(UpcomingLotDto::reopened))
        .containsExactly(true, false, false, false);
    assertThat(v.lastSet()).isTrue();
  }
}
