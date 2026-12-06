package com.paddleup.rooms.dto;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/**
 * A room log entry about retention (a previous squad or a retention setting saved), for the
 * auction's audit view. {@code id} is the room log row id.
 */
public record RetentionLogEntryDto(
    long id, String kind, UUID franchiseId, Instant at, Map<String, Object> detail) {}
