package com.paddleup.rooms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

/**
 * Every franchise's previous squad, for the Commissioner. {@code editable} is false once the
 * auction is scheduled. {@code costMode} is {@code slab} or {@code custom}.
 */
public record PreviousSquadsDto(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String costMode,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) boolean editable,
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<FranchiseSquad> franchises) {

  public record FranchiseSquad(
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID franchiseId,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<PreviousPlayer> players) {}

  public record PreviousPlayer(
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID playerId,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String name,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String country,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) String role,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<String> tags,
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) long basePrice,
      Long customCost) {}
}
