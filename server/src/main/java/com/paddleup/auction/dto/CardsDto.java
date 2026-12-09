package com.paddleup.auction.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.UUID;

/** The right-to-match cards a franchise holds. */
public record CardsDto(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID franchiseId,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) int cards) {}
