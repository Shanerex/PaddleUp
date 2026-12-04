package com.paddleup.packs.dto;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A player's career record in one format as imported: games played (null when the file gave none)
 * and display text per field, keyed by group id then field id. Only values the file held are here.
 */
public record CareerRecordDto(Integer played, Map<String, Map<String, String>> groups) {

  public CareerRecordDto {
    var copy = new LinkedHashMap<String, Map<String, String>>();
    if (groups != null) {
      groups.forEach((group, fields) -> copy.put(group, new LinkedHashMap<>(fields)));
    }
    groups = java.util.Collections.unmodifiableMap(copy);
  }

  /** True when the record holds at least one field value. */
  public boolean hasValues() {
    return groups.values().stream().anyMatch(fields -> !fields.isEmpty());
  }
}
