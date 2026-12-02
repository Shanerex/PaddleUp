package com.paddleup.packs.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.Map;

/** A player that passed every row rule: cleaned text, known role and tags, a whole price. */
public record ValidPlayer(
    @Schema(requiredMode = REQUIRED) String name,
    @Schema(requiredMode = REQUIRED) String country,
    @Schema(requiredMode = REQUIRED) String role,
    @Schema(requiredMode = REQUIRED) List<String> tags,
    @Schema(requiredMode = REQUIRED) long basePrice,
    @Schema(requiredMode = REQUIRED) String set,
    @Schema(nullable = true) String providerId,
    @Schema(requiredMode = REQUIRED) Map<String, CareerRecordDto> career) {

  public ValidPlayer {
    tags = List.copyOf(tags);
    career =
        career == null
            ? Map.of()
            : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(career));
  }

  /** A player with no career stats. */
  public ValidPlayer(
      String name,
      String country,
      String role,
      List<String> tags,
      long basePrice,
      String set,
      String providerId) {
    this(name, country, role, tags, basePrice, set, providerId, Map.of());
  }
}
