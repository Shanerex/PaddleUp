package com.paddleup.packs.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/** One group of a card's career stats: its id and the values it holds, in the pack's order. */
public record PickedGroupDto(
    @Schema(requiredMode = REQUIRED) String id,
    @Schema(requiredMode = REQUIRED) List<PickedValueDto> values) {

  public PickedGroupDto {
    values = values == null ? List.of() : List.copyOf(values);
  }
}
