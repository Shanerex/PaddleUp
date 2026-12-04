package com.paddleup.packs.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * How a pack names games played: {@code id} is the import column after the format, such as {@code
 * career.<format>.<id>}; {@code one} and {@code other} are the singular and plural lines, each with
 * a {@code {n}} placeholder for the count.
 */
public record CareerPlayedDto(
    @Schema(requiredMode = REQUIRED) String id,
    @Schema(requiredMode = REQUIRED) String one,
    @Schema(requiredMode = REQUIRED) String other) {}
