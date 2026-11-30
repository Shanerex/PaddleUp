package com.paddleup.packs.service;

import com.paddleup.packs.dto.CareerFieldDto;
import com.paddleup.packs.dto.CareerGroupDto;
import com.paddleup.packs.dto.CareerRecordDto;
import com.paddleup.packs.dto.CareerStatsBlockDto;
import com.paddleup.packs.dto.PickedGroupDto;
import com.paddleup.packs.dto.PickedStatsDto;
import com.paddleup.packs.dto.PickedValueDto;
import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;

/**
 * Chooses what a card shows from a player's career records: the first format in the pack's priority
 * list that holds at least one value the pack still declares. Pure and server-side, so every client
 * sees the same choice.
 */
public final class CareerStatsPicker {

  private CareerStatsPicker() {}

  /** The stats to show, or empty when the player has none in any declared format. */
  public static Optional<PickedStatsDto> pick(
      CareerStatsBlockDto block, Map<String, CareerRecordDto> career) {
    if (block == null || career == null || career.isEmpty()) {
      return Optional.empty();
    }
    for (var format : block.formats()) {
      CareerRecordDto record = career.get(format.id());
      if (record == null) {
        continue;
      }
      var groups = new ArrayList<PickedGroupDto>();
      for (CareerGroupDto group : block.groups()) {
        Map<String, String> held = record.groups().get(group.id());
        if (held == null) {
          continue;
        }
        var values = new ArrayList<PickedValueDto>();
        for (CareerFieldDto field : group.fields()) {
          String value = held.get(field.id());
          if (value != null && !value.isBlank()) {
            values.add(new PickedValueDto(field.id(), value));
          }
        }
        if (!values.isEmpty()) {
          groups.add(new PickedGroupDto(group.id(), values));
        }
      }
      if (!groups.isEmpty()) {
        return Optional.of(new PickedStatsDto(format.id(), record.played(), groups));
      }
    }
    return Optional.empty();
  }
}
