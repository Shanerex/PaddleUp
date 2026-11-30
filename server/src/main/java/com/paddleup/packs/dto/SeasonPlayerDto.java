package com.paddleup.packs.dto;

import static io.swagger.v3.oas.annotations.media.Schema.RequiredMode.REQUIRED;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** One player of a season dataset version. Immutable once imported. */
public record SeasonPlayerDto(
    @Schema(requiredMode = REQUIRED) UUID id,
    @Schema(requiredMode = REQUIRED) int position,
    @Schema(requiredMode = REQUIRED) String name,
    @Schema(requiredMode = REQUIRED) String country,
    @Schema(requiredMode = REQUIRED) String role,
    @Schema(requiredMode = REQUIRED) List<String> tags,
    @Schema(requiredMode = REQUIRED) long basePrice,
    @Schema(requiredMode = REQUIRED) String set,
    @Schema(nullable = true) String providerId,
    @Schema(requiredMode = REQUIRED) Map<String, CareerRecordDto> career) {

  public SeasonPlayerDto {
    tags = List.copyOf(tags);
    career = career == null ? Map.of() : Collections.unmodifiableMap(new LinkedHashMap<>(career));
  }

  /** A player with no career stats. */
  public SeasonPlayerDto(
      UUID id,
      int position,
      String name,
      String country,
      String role,
      List<String> tags,
      long basePrice,
      String set,
      String providerId) {
    this(id, position, name, country, role, tags, basePrice, set, providerId, Map.of());
  }
}
