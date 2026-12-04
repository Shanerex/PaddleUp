package com.paddleup.auction.service;

import static com.paddleup.auction.service.SquadScenario.A;
import static com.paddleup.auction.service.SquadScenario.B;
import static com.paddleup.auction.service.SquadScenario.T0;
import static com.paddleup.auction.service.SquadScenario.card;
import static org.assertj.core.api.Assertions.assertThat;

import com.paddleup.auction.model.AuctionEvent;
import com.paddleup.auction.model.AuctionState;
import com.paddleup.auction.model.Decision;
import com.paddleup.auction.model.EventKind;
import com.paddleup.auction.model.Events;
import com.paddleup.auction.model.Fix;
import com.paddleup.auction.model.Reason;
import com.paddleup.auction.model.SquadRules;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * 19-auction-summary AC-1, AC-3, AC-4, AC-5: who is flagged and why, who can fix it with which
 * player, and what a fix does to the state. Pure rules over a replayed state; no database.
 */
class SummaryRulesTest {

  private static final UUID USER = UUID.randomUUID();
  private static final Instant LATER = T0.plusSeconds(3600);

  /**
   * Lot 1.. are sold in turn to {@code wins}; every other lot goes unsold; then the auction ends.
   */
  private static AuctionState ended(
      SquadRules rules, long purse, List<SquadScenario.Card> pool, List<UUID> wins) {
    AuctionState s = SquadScenario.build(rules, purse, pool, wins);
    List<AuctionEvent> log = new ArrayList<>();
    long seq = s.lastSeq() + 1;
    for (int lot = wins.size() + 1; lot <= pool.size(); lot++) {
      if (lot > wins.size() + 1) {
        log.add(Events.lotOpened(seq++, T0, lot, T0.plusSeconds(20)));
      }
      log.add(Events.lotUnsold(seq++, T0, lot));
    }
    log.add(Events.auctionEnded(seq, LATER));
    return AuctionReducer.replay(s, log);
  }

  private static SquadRules rules(int min, int max, Map<String, Integer> roles) {
    return new SquadRules(min, max, roles, List.of());
  }

  private static Fix assign(UUID franchise, int lot) {
    return new Fix(Fix.Action.ASSIGN, UUID.randomUUID(), USER, franchise, lot, null);
  }

  private static Fix waive(UUID franchise, String reason) {
    return new Fix(Fix.Action.WAIVE, UUID.randomUUID(), USER, franchise, 0, reason);
  }

  private static AuctionState apply(AuctionState s, Decision d) {
    return AuctionReducer.replay(s, ((Decision.Accepted) d).events());
  }

  private static String rejected(Decision d) {
    return ((Decision.Rejected) d).reason();
  }

  /** A pool where a role minimum is missed by one franchise and the squad minimum by another. */
  private static AuctionState roleScenario() {
    return ended(
        rules(2, 5, Map.of("r2", 1)),
        1000,
        List.of(card("r1", 20), card("r1", 20), card("r2", 30), card("r2", 100), card("r1", 20)),
        List.of(A, A));
  }

  @Test
  void aFranchiseBelowTheSquadMinimumOrARoleMinimumIsFlaggedWithWhatItLacks() {
    AuctionState s = roleScenario();

    var a = SummaryRules.gaps(s, A);
    assertThat(a.squadShort()).isZero();
    assertThat(a.roles()).containsExactly(new SummaryRules.Need("r2", 0, 1));
    var b = SummaryRules.gaps(s, B);
    assertThat(b.squadShort()).isEqualTo(2);
    assertThat(b.roles()).containsExactly(new SummaryRules.Need("r2", 0, 1));
    assertThat(SummaryRules.open(s, A)).isTrue();
    assertThat(SummaryRules.open(s, B)).isTrue();
    assertThat(s.endedAt()).isEqualTo(LATER);
  }

  @Test
  void onlyAPlayerOfTheMissingRoleFillsARoleGapAndAnyPlayerFillsASquadOnlyGap() {
    AuctionState roles = roleScenario();
    assertThat(SummaryRules.fills(roles, A, roles.lots().get(2))).isTrue();
    assertThat(SummaryRules.fills(roles, A, roles.lots().get(4))).isFalse();

    AuctionState squadOnly =
        ended(
            rules(2, 5, Map.of()),
            1000,
            List.of(card("r1", 20), card("r2", 30), card("r1", 20)),
            List.of(A));
    assertThat(SummaryRules.open(squadOnly, A)).isTrue();
    assertThat(SummaryRules.fills(squadOnly, A, squadOnly.lots().get(1))).isTrue();
    assertThat(SummaryRules.fills(squadOnly, A, squadOnly.lots().get(2))).isTrue();
  }

  @Test
  void aFranchiseWithEveryMinimumMetIsNotFlagged() {
    AuctionState s =
        ended(
            rules(1, 5, Map.of("r1", 1)),
            1000,
            List.of(card("r1", 20), card("r1", 20)),
            List.of(A));
    assertThat(SummaryRules.gaps(s, A).empty()).isTrue();
    assertThat(SummaryRules.open(s, A)).isFalse();
  }

  @Test
  void aPlayerOverThePurseTheSquadMaxOrACategoryQuotaIsShownButBlocked() {
    var quota = new SquadRules.Quota("cap-cat", "tagged", 1);
    // A holds one tagged r1 player (40 spent of 100), so 60 is left; B holds nothing.
    SquadRules rules = new SquadRules(2, 2, Map.of(), List.of(quota));
    AuctionState s =
        ended(
            rules,
            100,
            List.of(
                card("r1", 40, "tagged"),
                card("r1", 100),
                card("r1", 20, "tagged"),
                card("r1", 20)),
            List.of(A));

    assertThat(SummaryRules.blocked(s, A, s.lots().get(1))).isEqualTo(Reason.PURSE);
    assertThat(SummaryRules.blocked(s, A, s.lots().get(2))).isEqualTo(Reason.QUOTA);
    assertThat(SummaryRules.blocked(s, A, s.lots().get(3))).isNull();
    assertThat(SummaryRules.blocked(s, B, s.lots().get(2))).isNull();

    AuctionState full =
        ended(rules(1, 1, Map.of()), 1000, List.of(card("r1", 20), card("r1", 20)), List.of(A));
    assertThat(SummaryRules.blocked(full, A, full.lots().get(1))).isEqualTo(Reason.SQUAD_FULL);
  }

  @Test
  void assigningTheRightPlayerAtBaseMovesPurseSquadAndPoolAndClearsTheFlagOnceMet() {
    AuctionState s = roleScenario();

    AuctionState after = apply(s, SummaryRules.decide(s, assign(A, 3), LATER));

    assertThat(after.purses().get(A)).isEqualTo(s.purses().get(A) - 30);
    assertThat(after.squads().get(A)).hasSize(3);
    assertThat(after.squads().get(A).getLast().price()).isEqualTo(30);
    assertThat(after.unsold()).doesNotContain(3);
    assertThat(SummaryRules.open(after, A)).isFalse();
    assertThat(SummaryRules.open(after, B)).isTrue();

    AuctionState partial = apply(s, SummaryRules.decide(s, assign(B, 3), LATER));
    // B still lacks one player for the squad minimum: the flag stays open until it is met.
    assertThat(SummaryRules.gaps(partial, B).roles()).isEmpty();
    assertThat(SummaryRules.gaps(partial, B).squadShort()).isEqualTo(1);
    assertThat(SummaryRules.open(partial, B)).isTrue();
  }

  @Test
  void anAssignIsRefusedOutsideEndedForTheWrongPlayerOrWhenStaleWithoutAnEvent() {
    AuctionState s = roleScenario();
    AuctionState live =
        SquadScenario.build(
            rules(2, 5, Map.of()), 1000, List.of(card("r1", 20), card("r1", 20)), List.of(A));

    assertThat(SummaryRules.decide(live, assign(A, 2), LATER))
        .isEqualTo(new Decision.PhaseError(Reason.NOT_ENDED));
    assertThat(rejected(SummaryRules.decide(s, assign(A, 5), LATER))).isEqualTo(Reason.NOT_FIT);
    assertThat(rejected(SummaryRules.decide(s, assign(A, 1), LATER))).isEqualTo(Reason.NOT_UNSOLD);
    assertThat(rejected(SummaryRules.decide(s, assign(A, 99), LATER))).isEqualTo(Reason.NOT_UNSOLD);
    assertThat(rejected(SummaryRules.decide(s, assign(UUID.randomUUID(), 3), LATER)))
        .isEqualTo(Reason.NOT_A_FRANCHISE);

    AuctionState after = apply(s, SummaryRules.decide(s, assign(A, 3), LATER));
    // Repeated with a fresh intent: A's flag is cleared, and the player is gone for B; no change.
    assertThat(rejected(SummaryRules.decide(after, assign(A, 3), LATER)))
        .isEqualTo(Reason.NOT_FLAGGED);
    assertThat(rejected(SummaryRules.decide(after, assign(A, 4), LATER)))
        .isEqualTo(Reason.NOT_FLAGGED);
    assertThat(rejected(SummaryRules.decide(after, assign(B, 3), LATER)))
        .isEqualTo(Reason.NOT_UNSOLD);
  }

  @Test
  void aBlockedPlayerCannotBeAssignedEvenIfTheClientSendsIt() {
    AuctionState s =
        ended(rules(2, 5, Map.of()), 100, List.of(card("r1", 40), card("r1", 100)), List.of(A));

    assertThat(rejected(SummaryRules.decide(s, assign(A, 2), LATER))).isEqualTo(Reason.PURSE);
  }

  @Test
  void aWaiverNeedsACleanReasonLogsItAndStopsTheFlagCountingAsOpen() {
    AuctionState s = roleScenario();

    assertThat(rejected(SummaryRules.decide(s, waive(A, "   "), LATER)))
        .isEqualTo(Reason.REASON_REQUIRED);
    assertThat(rejected(SummaryRules.decide(s, waive(A, null), LATER)))
        .isEqualTo(Reason.REASON_REQUIRED);
    assertThat(rejected(SummaryRules.decide(s, waive(A, "x".repeat(141)), LATER)))
        .isEqualTo(Reason.REASON_TOO_LONG);
    assertThat(rejected(SummaryRules.decide(s, waive(A, "x".repeat(5000)), LATER)))
        .isEqualTo(Reason.REASON_TOO_LONG);

    Decision d = SummaryRules.decide(s, waive(A, "<b>No keeper</b> in\n the pool"), LATER);
    AuctionEvent event = ((Decision.Accepted) d).events().get(0);
    assertThat(event.kind()).isEqualTo(EventKind.FLAG_WAIVED);
    assertThat(event.text("reason")).isEqualTo("No keeper in the pool");
    AuctionState after = apply(s, d);
    assertThat(after.waivers()).containsEntry(A, "No keeper in the pool");
    assertThat(SummaryRules.open(after, A)).isFalse();
    assertThat(SummaryRules.open(after, B)).isTrue();

    assertThat(rejected(SummaryRules.decide(after, waive(A, "again"), LATER)))
        .isEqualTo(Reason.NOT_FLAGGED);
    assertThat(rejected(SummaryRules.decide(after, assign(A, 3), LATER)))
        .isEqualTo(Reason.NOT_FLAGGED);
    assertThat(SummaryRules.decide(s, waive(B, "r"), LATER)).isInstanceOf(Decision.Accepted.class);
  }

  @Test
  void aWaiverIsRefusedBeforeTheAuctionEnds() {
    AuctionState live =
        SquadScenario.build(
            rules(2, 5, Map.of()), 1000, List.of(card("r1", 20), card("r1", 20)), List.of(A));
    assertThat(SummaryRules.decide(live, waive(A, "reason"), LATER))
        .isEqualTo(new Decision.PhaseError(Reason.NOT_ENDED));
  }
}
