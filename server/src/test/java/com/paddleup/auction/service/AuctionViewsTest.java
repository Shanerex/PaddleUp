package com.paddleup.auction.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;

/** The state view's own arithmetic. */
class AuctionViewsTest {

  @Test
  void resumeLobbySecondsRoundsUpSoALobbyIsNeverZeroSeconds() {
    assertThat(AuctionViews.lobbySeconds(Duration.ofMillis(500))).isEqualTo(1);
    assertThat(AuctionViews.lobbySeconds(Duration.ofMillis(90_500))).isEqualTo(91);
    assertThat(AuctionViews.lobbySeconds(Duration.ofMillis(1))).isEqualTo(1);
  }

  @Test
  void aWholeNumberOfSecondsIsUnchanged() {
    assertThat(AuctionViews.lobbySeconds(Duration.ofMinutes(2))).isEqualTo(120);
    assertThat(AuctionViews.lobbySeconds(Duration.ofSeconds(1))).isEqualTo(1);
  }

  @Test
  void aLotViewCarriesItsStatsAndNullWhenThereAreNone() {
    var stats =
        new com.paddleup.packs.dto.PickedStatsDto(
            "f1",
            null,
            java.util.List.of(
                new com.paddleup.packs.dto.PickedGroupDto(
                    "g1", java.util.List.of(new com.paddleup.packs.dto.PickedValueDto("a", "1")))));
    var with =
        new com.paddleup.auction.model.Lot(
            1,
            java.util.UUID.randomUUID(),
            "Ann",
            "Chile",
            "r",
            java.util.List.of(),
            "S",
            0,
            20,
            stats);
    var without =
        new com.paddleup.auction.model.Lot(
            2, java.util.UUID.randomUUID(), "Bo", "Chile", "r", java.util.List.of(), "S", 1, 20);

    assertThat(AuctionViews.lot(with).stats()).isEqualTo(stats);
    assertThat(AuctionViews.lot(without).stats()).isNull();
  }
}
