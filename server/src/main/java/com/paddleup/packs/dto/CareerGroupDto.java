package com.paddleup.packs.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** An ordered set of career-stat fields shown together under one heading. */
public record CareerGroupDto(
    @Schema(requiredMode = REQUIRED) String id,
    @Schema(requiredMode = REQUIRED) String label,
    @Schema(requiredMode = REQUIRED) List<CareerFieldDto> fields) {

  public CareerGroupDto {
    fields = fields == null ? List.of() : List.copyOf(fields);
  }
}
