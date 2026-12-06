package com.paddleup.auction.model;

import java.util.List;
import java.util.UUID;

/**
 * A franchise's retention picks: pool player ids in pick order. It replaces the franchise's saved
 * selection. {@code franchiseId} is null when the caller owns no franchise.
 */
public record RetentionPicks(UUID intentId, UUID actor, UUID franchiseId, List<UUID> players) {

  public RetentionPicks {
    players = List.copyOf(players);
  }
}
