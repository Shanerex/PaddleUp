package com.paddleup.packs.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * The pack's career-stats vocabulary: formats in priority order (the first one a player has is the
 * one shown), groups and fields in display order, and the line shown when a player has none.
 */
public record CareerStatsBlockDto(
    @Schema(requiredMode = REQUIRED) List<CareerFormatDto> formats,
    @Schema(requiredMode = REQUIRED) List<CareerGroupDto> groups,
    @Schema(requiredMode = REQUIRED) String emptyState) {

  public CareerStatsBlockDto {
    formats = formats == null ? List.of() : List.copyOf(formats);
    groups = groups == null ? List.of() : List.copyOf(groups);
  }
}
