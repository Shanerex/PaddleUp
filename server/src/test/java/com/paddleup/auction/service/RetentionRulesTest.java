package com.paddleup.auction.service;

import static com.paddleup.auction.service.RetentionFixtures.A;
import static com.paddleup.auction.service.RetentionFixtures.B;
import static com.paddleup.auction.service.RetentionFixtures.C;
import static com.paddleup.auction.service.RetentionFixtures.PB1;
import static com.paddleup.auction.service.RetentionFixtures.PC1;
import static com.paddleup.auction.service.RetentionFixtures.PC2;
import static com.paddleup.auction.service.RetentionFixtures.PU1;
import static com.paddleup.auction.service.RetentionFixtures.T0;
import static com.paddleup.auction.service.RetentionFixtures.USER_A;
import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Decision;
import com.paddleup.auction.model.EventKind;
import com.paddleup.auction.model.Events;
import com.paddleup.auction.model.Reason;
import com.paddleup.auction.model.Retained;
import com.paddleup.auction.model.RetentionPicks;
import com.paddleup.auction.model.RetentionSnapshot;
import com.paddleup.auction.util.RetentionRules;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** AC-2, AC-3, AC-4, AC-7: slab and custom costs, limits, summaries and the window decisions. */
class RetentionRulesTest {

  private static final RetentionSnapshot SLAB = RetentionFixtures.snapshot(false);
  private static final RetentionSnapshot CUSTOM = RetentionFixtures.snapshot(true);

  @Test
  void slabCostFollowsPickOrderWithinATagAndEachTagHasItsOwnSlab() {
    // PC1 and PC2 are both "cap": the first costs 50, the second 40; PU1 is the only "unc" pick.
    var picks = List.of(PC1, PU1, PC2);

    assertThat(RetentionRules.price(SLAB, picks, 0)).contains(50L);
    assertThat(RetentionRules.price(SLAB, picks, 1)).contains(10L);
    assertThat(RetentionRules.price(SLAB, picks, 2)).contains(40L);
    // Picked the other way round, the order decides which one costs more.
    assertThat(RetentionRules.price(SLAB, List.of(PC2, PC1), 0)).contains(50L);
    assertThat(RetentionRules.price(SLAB, List.of(PC2, PC1), 1)).contains(40L);
  }

  @Test
  void customCostIsThePerPlayerCostWhateverTheOrder() {
    assertThat(RetentionRules.price(CUSTOM, List.of(PC2, PC1), 0)).contains(20L);
    assertThat(RetentionRules.price(CUSTOM, List.of(PC2, PC1), 1)).contains(70L);
    var summary = RetentionRules.summary(CUSTOM, A, List.of(PC2, PC1, PU1));
    assertThat(summary.cost()).isEqualTo(120);
    assertThat(summary.purseAfter()).isEqualTo(880);
  }

  @Test
  void aValidPickSetIsAllowedAndSummarisedWithUsedRemainingPurseAndCards() {
    assertThat(RetentionRules.check(SLAB, A, List.of(PC1, PU1))).isEmpty();

    var summary = RetentionRules.summary(SLAB, A, List.of(PC1, PU1));

    assertThat(summary.used()).isEqualTo(2);
    assertThat(summary.maxRetentions()).isEqualTo(3);
    assertThat(summary.cards()).isEqualTo(1);
    assertThat(summary.cost()).isEqualTo(60);
    assertThat(summary.purseAfter()).isEqualTo(940);
    assertThat(summary.tags())
        .containsExactly(
            new RetentionRules.TagUse("cap", 1, 2), new RetentionRules.TagUse("unc", 1, 1));
  }

  @Test
  void anotherFranchisesPlayerAnExtraPickATagOverTheLimitAndADuplicateAreRefused() {
    assertThat(RetentionRules.check(SLAB, A, List.of(PB1))).contains(Reason.NOT_OWN_PLAYER);
    assertThat(RetentionRules.check(SLAB, A, List.of(UUID.randomUUID())))
        .contains(Reason.NOT_OWN_PLAYER);
    assertThat(RetentionRules.check(SLAB, A, List.of(PC1, PC1))).contains(Reason.DUPLICATE_PICK);
    assertThat(RetentionRules.check(SLAB, B, List.of(PB1, PB1))).contains(Reason.DUPLICATE_PICK);
    // Three "cap" players would break the limit of 2 even though R is 3.
    var tight =
        new RetentionSnapshot(
            3,
            SLAB.tagLimits(),
            "slab",
            SLAB.slabs(),
            1000,
            List.of(
                SLAB.players().get(0),
                SLAB.players().get(1),
                SLAB.players().get(2),
                new RetentionSnapshot.Player(
                    UUID.randomUUID(), A, "Another", "Chile", "r1", List.of("cap"), null)));
    UUID extra = tight.players().get(3).id();
    assertThat(RetentionRules.check(tight, A, List.of(PC1, PC2, extra))).contains(Reason.TAG_LIMIT);
    var small =
        new RetentionSnapshot(1, SLAB.tagLimits(), "slab", SLAB.slabs(), 1000, SLAB.players());
    assertThat(RetentionRules.check(small, A, List.of(PC1, PU1))).contains(Reason.RETENTION_LIMIT);
  }

  @Test
  void theSizeIsCheckedBeforeAnyPlayerLookup() {
    // Over the limit and every id unknown: the size answers first, with no lookup per id.
    List<UUID> many =
        java.util.stream.IntStream.range(0, 50).mapToObj(i -> UUID.randomUUID()).toList();
    assertThat(RetentionRules.check(SLAB, A, many)).contains(Reason.RETENTION_LIMIT);
  }

  @Test
  void aFranchiseWithoutAPreviousSquadHasNothingToKeepAndNoCards() {
    assertThat(RetentionRules.check(SLAB, C, List.of())).contains(Reason.NO_PREVIOUS_SQUAD);
    var summary = RetentionRules.summary(SLAB, C, List.of());
    assertThat(summary.hasPrevious()).isFalse();
    assertThat(summary.cards()).isZero();
    assertThat(summary.maxRetentions()).isZero();
  }

  @Test
  void picksThatCostMoreThanThePurseOrHaveNoPriceAreRefused() {
    var poor = new RetentionSnapshot(3, SLAB.tagLimits(), "slab", SLAB.slabs(), 55, SLAB.players());
    assertThat(RetentionRules.check(poor, A, List.of(PC1, PU1))).contains(Reason.PURSE);
    assertThat(RetentionRules.check(poor, A, List.of(PC1))).isEmpty();
    // Custom mode with a missing cost, and a slab that runs out: no cost.
    var unpriced =
        new RetentionSnapshot(
            3,
            CUSTOM.tagLimits(),
            "custom",
            List.of(),
            1000,
            List.of(
                new RetentionSnapshot.Player(PC1, A, "PC1", "Chile", "r1", List.of("cap"), null)));
    assertThat(RetentionRules.check(unpriced, A, List.of(PC1))).contains(Reason.NO_COST);
  }

  @Test
  void picksAreSavedWhileTheWindowIsOpenAndReplaceEachOther() {
    AuctionState open = RetentionFixtures.windowOpen();
    Instant now = T0.plusSeconds(60);

    var first =
        RetentionPlay.decidePicks(
            open, new RetentionPicks(UUID.randomUUID(), USER_A, A, List.of(PC1)), now);
    assertThat(first).isInstanceOf(Decision.Accepted.class);
    var after = AuctionReducer.replay(open, ((Decision.Accepted) first).events());
    var second =
        RetentionPlay.decidePicks(
            after, new RetentionPicks(UUID.randomUUID(), USER_A, A, List.of(PU1, PC2)), now);
    after = AuctionReducer.replay(after, ((Decision.Accepted) second).events());

    assertThat(after.retention().picks().get(A)).containsExactly(PU1, PC2);
    assertThat(after.retention().open()).isTrue();
  }

  @Test
  void picksAreRefusedWithAReasonAfterCloseOrForAFranchiseWithoutASquad() {
    Instant now = T0.plusSeconds(60);
    var open = RetentionFixtures.windowOpen();

    assertThat(
            RetentionPlay.decidePicks(
                open, new RetentionPicks(UUID.randomUUID(), USER_A, C, List.of()), now))
        .isEqualTo(new Decision.Rejected(Reason.NO_PREVIOUS_SQUAD));
    assertThat(
            RetentionPlay.decidePicks(
                open, new RetentionPicks(UUID.randomUUID(), USER_A, null, List.of()), now))
        .isEqualTo(new Decision.Rejected(Reason.NOT_A_FRANCHISE));
    assertThat(
            RetentionPlay.decidePicks(
                open, new RetentionPicks(UUID.randomUUID(), USER_A, B, List.of(PC1)), now))
        .isEqualTo(new Decision.Rejected(Reason.NOT_OWN_PLAYER));
    // At the close instant the window is over, even before the tick has closed it.
    assertThat(
            RetentionPlay.decidePicks(
                open,
                new RetentionPicks(UUID.randomUUID(), USER_A, A, List.of(PC1)),
                T0.plusSeconds(3600)))
        .isEqualTo(new Decision.Rejected(Reason.RETENTION_CLOSED));
    var closed = RetentionFixtures.windowClosed();
    assertThat(
            RetentionPlay.decidePicks(
                closed, new RetentionPicks(UUID.randomUUID(), USER_A, A, List.of(PC1)), now))
        .isEqualTo(new Decision.Rejected(Reason.RETENTION_CLOSED));
  }

  @Test
  void closeAppliesCostsCardsAndPrevFranchiseAndWarnsWhenThePoolIsShort() {
    AuctionState open =
        AuctionReducer.apply(
            RetentionFixtures.windowOpen(),
            Events.retentionSaved(2, T0, A, USER_A, UUID.randomUUID(), List.of(PC1, PU1)));
    Instant at = T0.plusSeconds(3600);

    assertThat(RetentionPlay.due(open, at.minusSeconds(1))).isFalse();
    assertThat(RetentionPlay.due(open, at)).isTrue();
    var events =
        RetentionPlay.close(
            open, at, null, null, kept -> Optional.of("pool short by " + kept.size()));

    assertThat(events)
        .extracting("kind")
        .containsExactly(EventKind.RETENTION_CLOSED, EventKind.POOL_SHORT);
    var closed = AuctionReducer.replay(open, events);
    var window = closed.retention();
    assertThat(window.open()).isFalse();
    assertThat(window.applied().get(A))
        .containsExactly(new Retained(PC1, 50), new Retained(PU1, 10));
    assertThat(window.cards().get(A)).isEqualTo(1);
    assertThat(window.cards().get(B)).isEqualTo(3);
    assertThat(window.cards()).doesNotContainKey(C);
    assertThat(window.prevFranchise()).containsEntry(PC2, A).containsEntry(PB1, B);
    assertThat(window.prevFranchise()).doesNotContainKeys(PC1, PU1);
    assertThat(window.poolShort()).isEqualTo("pool short by 2");
    assertThat(RetentionPlay.due(closed, at.plusSeconds(1))).isFalse();
  }

  @Test
  void aBigEnoughPoolAddsNoWarningAndAnEarlyCloseNamesTheActor() {
    var open = RetentionFixtures.windowOpen();

    var events =
        RetentionPlay.close(
            open, T0.plusSeconds(5), USER_A, UUID.randomUUID(), kept -> Optional.empty());

    assertThat(events).hasSize(1);
    assertThat(events.get(0).payload()).containsEntry("early", true);
    assertThat(events.get(0).actorUserId()).isEqualTo(USER_A);
    assertThat(AuctionReducer.replay(open, events).retention().poolShort()).isNull();
  }
}
