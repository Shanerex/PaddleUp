package com.paddleup.auction.dto;

import java.util.UUID;

/**
 * A player a franchise holds and what it paid; {@code retained} marks one kept before the auction.
 */
public record SquadEntryDto(int lot, UUID playerId, long price, boolean retained) {}
