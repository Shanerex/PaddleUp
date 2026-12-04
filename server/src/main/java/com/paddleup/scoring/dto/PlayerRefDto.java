package com.paddleup.scoring.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** A pool player as the season screens name it. {@code role} is the pack role id. */
public record PlayerRefDto(
    @Schema(requiredMode = REQUIRED) UUID poolPlayerId,
    @Schema(requiredMode = REQUIRED) String name,
    @Schema(requiredMode = REQUIRED) String role) {}
