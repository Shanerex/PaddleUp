package com.paddleup.packs.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

/** One stat a career-stats group shows; {@code id} is opaque, {@code label} is shown. */
public record CareerFieldDto(
    @Schema(requiredMode = REQUIRED) String id, @Schema(requiredMode = REQUIRED) String label) {}
