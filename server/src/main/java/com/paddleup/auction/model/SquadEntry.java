package com.paddleup.auction.model;

import java.util.UUID;

/**
 * A player a franchise holds, at the price it paid. {@code retained} marks a player kept before the
 * auction; such a player's lot is never played, so it cannot be skipped or re-opened.
 */
public record SquadEntry(int lot, UUID playerId, long price, boolean retained) {

  /** A player won at the auction. */
  public SquadEntry(int lot, UUID playerId, long price) {
    this(lot, playerId, price, false);
  }
}
