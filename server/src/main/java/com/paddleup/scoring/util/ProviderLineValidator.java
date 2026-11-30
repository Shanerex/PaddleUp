package com.paddleup.scoring.util;

import com.paddleup.packs.dto.StatDto;
import com.paddleup.packs.dto.StatLineDto;
import com.paddleup.scoring.dto.ProviderStatLineDto;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Checks one provider line against the pack's stat vocabulary and the same value limits manual
 * entry keeps ({@link StatValues}). A line with any bad field is refused whole, naming the first
 * bad field in a fixed order (stats by id, then events by stat and type) and the reason. Stateless.
 */
public final class ProviderLineValidator {

  public static final String UNKNOWN_STAT = "unknown_stat";
  public static final String UNKNOWN_EVENT_TYPE = "unknown_event_type";

  private ProviderLineValidator() {}

  /** The normalised values of a good line, or the reason and field of a refused one. */
  public record Verdict(
      Map<String, BigDecimal> stats,
      Map<String, Map<String, BigDecimal>> events,
      String reason,
      String field) {

    public boolean valid() {
      return reason == null;
    }

    public ProviderStatLineDto toLine(java.util.UUID seasonPlayerId) {
      return new ProviderStatLineDto(seasonPlayerId, stats, events);
    }
  }

  public static Verdict check(List<StatDto> schema, StatLineDto line) {
    Map<String, StatDto> byId =
        schema.stream().collect(Collectors.toMap(StatDto::id, Function.identity()));
    Map<String, BigDecimal> stats = new LinkedHashMap<>();
    for (var entry : new TreeMap<>(line.stats()).entrySet()) {
      StatDto stat = byId.get(entry.getKey());
      if (stat == null) {
        return refused(UNKNOWN_STAT, entry.getKey());
      }
      StatValues.Check checked = StatValues.check(stat, entry.getValue());
      if (!checked.valid()) {
        return refused(checked.reason(), entry.getKey());
      }
      stats.put(entry.getKey(), checked.value());
    }
    Map<String, Map<String, BigDecimal>> events = new LinkedHashMap<>();
    for (var byStat : new TreeMap<>(line.events()).entrySet()) {
      StatDto stat = byId.get(byStat.getKey());
      if (stat == null) {
        return refused(UNKNOWN_STAT, byStat.getKey());
      }
      Map<String, BigDecimal> counts = new LinkedHashMap<>();
      for (var type : new TreeMap<>(byStat.getValue()).entrySet()) {
        String field = byStat.getKey() + "/" + type.getKey();
        if (!stat.eventTypes().contains(type.getKey())) {
          return refused(UNKNOWN_EVENT_TYPE, field);
        }
        BigDecimal count = type.getValue() == null ? null : BigDecimal.valueOf(type.getValue());
        StatValues.Check checked = StatValues.check(stat, count);
        if (!checked.valid()) {
          return refused(checked.reason(), field);
        }
        counts.put(type.getKey(), checked.value());
      }
      events.put(byStat.getKey(), counts);
    }
    return new Verdict(stats, events, null, null);
  }

  private static Verdict refused(String reason, String field) {
    return new Verdict(Map.of(), Map.of(), reason, field);
  }
}
