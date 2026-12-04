package com.paddleup.packs.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;

/** One field's display text, such as {@code 1,412} or {@code 4/19}; the pack labels the id. */
public record PickedValueDto(
    @Schema(requiredMode = REQUIRED) String id, @Schema(requiredMode = REQUIRED) String value) {}
