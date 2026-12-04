package com.paddleup.packs.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * The career stats a card shows: one format, chosen by the server as the first in the pack's
 * priority list that the player has values in. Groups and values follow the pack's order and a
 * group with no values is absent. Labels are the pack's, looked up by id.
 */
public record PickedStatsDto(
    @Schema(requiredMode = REQUIRED, description = "A format id from the pack's career stats")
        String format,
    @Schema(nullable = true, description = "Games played in the format, when the data had it")
        Integer played,
    @Schema(requiredMode = REQUIRED) List<PickedGroupDto> groups) {

  public PickedStatsDto {
    groups = groups == null ? List.of() : List.copyOf(groups);
  }
}
