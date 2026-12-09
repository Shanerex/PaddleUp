package com.paddleup.auction.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A role minimum a franchise does not meet: it holds {@code have} of {@code role}, needs {@code
 * min}.
 */
public record RoleNeedDto(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String role,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int have,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int min) {}
