package com.paddleup.scoring.service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** AC-10, AC-14: the per-player source chip follows the same words as the match chip. */
class MatchChipsTest {

  @Test
  void aPlayerChipIsProviderManualBothOrNone() {
    assertThat(MatchChips.ofPlayer(true, false)).isEqualTo("PROVIDER");
    assertThat(MatchChips.ofPlayer(false, true)).isEqualTo("MANUAL");
    assertThat(MatchChips.ofPlayer(true, true)).isEqualTo("PROVIDER_MANUAL");
    assertThat(MatchChips.ofPlayer(false, false)).isNull();
  }
}
