package com.paddleup.rooms.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;
import java.util.UUID;

/**
 * The whole previous squad of one franchise, in pick order; it replaces what was saved. {@code
 * customCost} is required in a room that prices retentions by hand and ignored otherwise.
 */
public record PreviousSquadRequest(
    @Schema(requiredMode = Schema.RequiredMode.REQUIRED) List<PreviousSquadMember> players) {

  public record PreviousSquadMember(
      @Schema(requiredMode = Schema.RequiredMode.REQUIRED) UUID playerId, Long customCost) {}
}
