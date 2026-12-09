package com.paddleup.auction.model;

import java.util.UUID;

/** A pool player a franchise kept before the auction, at the cost it was charged. */
public record Retained(UUID playerId, long cost) {}
