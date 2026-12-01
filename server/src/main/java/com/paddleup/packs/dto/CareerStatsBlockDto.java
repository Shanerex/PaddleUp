package com.paddleup.packs.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * The pack's career-stats vocabulary: formats in priority order (the first one a player has is the
 * one shown), groups and fields in display order, the line shown when a player has none, the panel
 * heading (a template with a {@code {format}} placeholder) and how games played are named.
 */
public record CareerStatsBlockDto(
    @Schema(requiredMode = REQUIRED) List<CareerFormatDto> formats,
    @Schema(requiredMode = REQUIRED) List<CareerGroupDto> groups,
    @Schema(requiredMode = REQUIRED) String emptyState,
    @Schema(requiredMode = REQUIRED) String heading,
    @Schema(requiredMode = REQUIRED) CareerPlayedDto played) {

  public CareerStatsBlockDto {
    formats = formats == null ? List.of() : List.copyOf(formats);
    groups = groups == null ? List.of() : List.copyOf(groups);
  }

  /**
   * True when every part a card needs is present; snapshots taken before a part existed lack it.
   */
  public boolean complete() {
    return !formats.isEmpty()
        && !groups.isEmpty()
        && emptyState != null
        && heading != null
        && played != null;
  }
}
