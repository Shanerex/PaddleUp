package com.paddleup.scoring.model;

import java.math.BigDecimal;
import java.util.UUID;

/** The stored total of one pool player in one match, without its rule lines. */
public record PointsTotal(String matchId, UUID poolPlayerId, BigDecimal total) {}
