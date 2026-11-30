package com.paddleup.packs.dto;

import java.time.Instant;
import java.util.List;

/**
 * The stats of one match, in the pack's stat schema. {@code completed} is false while the provider
 * has not finished the match (its lines are then ignored); {@code completedAt} is the provider's
 * finish time and may be null.
 */
public record StatSheetDto(
    String externalMatchId, List<StatLineDto> lines, boolean completed, Instant completedAt) {
  public StatSheetDto {
    lines = lines == null ? List.of() : List.copyOf(lines);
  }

  /** A completed match with no known finish time. */
  public StatSheetDto(String externalMatchId, List<StatLineDto> lines) {
    this(externalMatchId, lines, true, null);
  }
}
