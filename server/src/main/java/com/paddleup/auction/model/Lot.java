package com.paddleup.auction.model;

import com.paddleup.packs.dto.PickedStatsDto;
import java.util.List;
import java.util.UUID;

/**
 * One player up for auction: the card frozen at go-live, numbered from 1 in play order. {@code
 * stats} is the career stats the card shows, or null when the player has none.
 */
public record Lot(
    int no,
    UUID playerId,
    String name,
    String country,
    String role,
    List<String> tags,
    String set,
    int position,
    long basePrice,
    PickedStatsDto stats) {

  public Lot {
    tags = List.copyOf(tags);
  }

  /** A card with no career stats. */
  public Lot(
      int no,
      UUID playerId,
      String name,
      String country,
      String role,
      List<String> tags,
      String set,
      int position,
      long basePrice) {
    this(no, playerId, name, country, role, tags, set, position, basePrice, null);
  }
}
