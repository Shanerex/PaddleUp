package com.paddleup.scoring.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Why a trigger was refused. {@code runId} names the active run for {@code run_active} and the
 * refused record otherwise; {@code retryAt} is when to try again, when that is known.
 */
public record RunRefusalDto(String error, String message, UUID runId, Instant retryAt) {}
