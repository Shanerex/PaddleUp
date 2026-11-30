package com.paddleup.packs.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.paddleup.packs.dto.StatLineDto;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.packs.exception.AdapterCallException;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * What every data adapter must do, run for each adapter by a subclass that supplies it, the pack's
 * schema check, a completed and a not-completed match, and a way to count calls and fail the next
 * one.
 */
public abstract class DataAdapterContractTest {

  protected abstract DataAdapter adapter();

  /** The problems the pack's stat schema finds in the sheet; empty means valid. */
  protected abstract List<String> schemaProblems(StatSheetDto sheet);

  protected abstract String completedMatchId();

  protected abstract String notCompletedMatchId();

  protected abstract String knownExternalPlayerId();

  protected abstract String unknownExternalPlayerId();

  /** Provider calls the adapter has made so far. */
  protected abstract int providerCalls();

  /** The next provider call times out or is rate limited. */
  protected abstract void failNextCallTransiently();

  /** The next provider call answers with something that can never be read. */
  protected abstract void failNextCallPermanently();

  @Test
  void theKeyIsNotBlank() {
    assertThat(adapter().key()).isNotBlank();
  }

  @Test
  void aCompletedMatchGivesLinesInThePacksStatSchema() {
    StatSheetDto sheet = adapter().fetchStats(completedMatchId());

    assertThat(sheet.externalMatchId()).isEqualTo(completedMatchId());
    assertThat(sheet.completed()).isTrue();
    assertThat(sheet.lines()).isNotEmpty();
    assertThat(schemaProblems(sheet)).isEmpty();
    for (StatLineDto line : sheet.lines()) {
      assertThat(line.playerId()).isNotBlank();
      assertThat(line.stats().values()).allSatisfy(v -> assertThat(v).isNotNull());
      assertThat(line.stats().values()).noneMatch(v -> v.compareTo(BigDecimal.ZERO) < 0);
    }
  }

  @Test
  void aMatchNotCompletedSaysSo() {
    StatSheetDto sheet = adapter().fetchStats(notCompletedMatchId());

    assertThat(sheet.completed()).isFalse();
  }

  @Test
  void fetchStatsAndListFixturesMakeExactlyOneProviderCallEach() {
    int before = providerCalls();
    adapter().fetchStats(completedMatchId());
    assertThat(providerCalls() - before).isEqualTo(1);

    before = providerCalls();
    adapter()
        .listFixtures(Instant.parse("2027-04-01T00:00:00Z"), Instant.parse("2027-04-30T00:00:00Z"));
    assertThat(providerCalls() - before).isEqualTo(1);
  }

  @Test
  void mapPlayerIdMakesNoProviderCallAndKnowsOnlyItsOwnPlayers() {
    int before = providerCalls();

    assertThat(adapter().mapPlayerId(knownExternalPlayerId()))
        .hasValueSatisfying(id -> assertThat(id).isNotBlank());
    assertThat(adapter().mapPlayerId(unknownExternalPlayerId())).isEmpty();

    assertThat(providerCalls() - before).isZero();
  }

  @Test
  void aTransientFailureIsRetryableAndNeverNamesAKeyOrUrl() {
    failNextCallTransiently();

    assertThatThrownBy(() -> adapter().fetchStats(completedMatchId()))
        .isInstanceOfSatisfying(
            AdapterCallException.class,
            e -> {
              assertThat(e.retryable()).isTrue();
              assertThat(e.getMessage()).doesNotContain("http", "apikey", "key=");
            });
  }

  @Test
  void anUnreadableAnswerIsNotRetryable() {
    failNextCallPermanently();

    assertThatThrownBy(() -> adapter().fetchStats(completedMatchId()))
        .isInstanceOfSatisfying(
            AdapterCallException.class, e -> assertThat(e.retryable()).isFalse());
  }
}
