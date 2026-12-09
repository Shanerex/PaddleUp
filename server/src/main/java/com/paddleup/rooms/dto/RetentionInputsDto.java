package com.paddleup.rooms.dto;

import com.paddleup.packs.dto.PresetDto;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * What the auction freezes when a Continue schedule is submitted: the room's retention rules and
 * every franchise's previous squad with the player cards the retention page shows. {@code
 * defaultMode} is the schedule mode a request without one takes (the pack preset's).
 */
public record RetentionInputsDto(
    String defaultMode,
    int maxRetentions,
    Map<String, Integer> tagLimits,
    String costMode,
    List<PresetDto.Slab> slabs,
    long purse,
    List<Squad> squads) {

  /** One franchise's previous squad, in the Commissioner's order. */
  public record Squad(UUID franchiseId, List<Member> players) {}

  /** A previous-squad player; {@code customCost} is null in slab mode or when none was set. */
  public record Member(
      UUID playerId,
      String name,
      String country,
      String role,
      List<String> tags,
      Long customCost) {}
}
