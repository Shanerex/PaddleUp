package com.paddleup.packs.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

/** One format a player's career stats are kept in; {@code id} is opaque, {@code label} is shown. */
public record CareerFormatDto(
    @Schema(requiredMode = REQUIRED) String id, @Schema(requiredMode = REQUIRED) String label) {}
