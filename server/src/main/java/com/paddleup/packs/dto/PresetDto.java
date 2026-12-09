package com.paddleup.packs.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.List;
import java.util.Map;

/**
 * A room preset. Amounts are whole numbers of the smallest unit of {@code currencyCode}; the
 * display unit says how to show them.
 */
public record PresetDto(
    String id,
    String label,
    long purse,
    String currencyCode,
    DisplayUnit displayUnit,
    List<IncrementStep> incrementLadder,
    int squadMin,
    int squadMax,
    Map<String, Integer> roleMinimums,
    Retention retention,
    Integer poolSize) {

  public PresetDto(
      String id,
      String label,
      long purse,
      String currencyCode,
      DisplayUnit displayUnit,
      List<IncrementStep> incrementLadder,
      int squadMin,
      int squadMax,
      Map<String, Integer> roleMinimums,
      Retention retention) {
    this(
        id,
        label,
        purse,
        currencyCode,
        displayUnit,
        incrementLadder,
        squadMin,
        squadMax,
        roleMinimums,
        retention,
        null);
  }

  public PresetDto {
    incrementLadder = copyOf("incrementLadder", incrementLadder);
    roleMinimums = copyOf("roleMinimums", roleMinimums);
  }

  /** Immutable copy; null reads as empty and a null element or value is rejected by name. */
  private static <T> List<T> copyOf(String field, List<T> list) {
    if (list == null) {
      return List.of();
    }
    if (list.stream().anyMatch(java.util.Objects::isNull)) {
      throw new IllegalArgumentException(field + " must not contain null");
    }
    return List.copyOf(list);
  }

  private static <K, V> Map<K, V> copyOf(String field, Map<K, V> map) {
    if (map == null) {
      return Map.of();
    }
    if (map.values().stream().anyMatch(java.util.Objects::isNull)) {
      throw new IllegalArgumentException(field + " must not contain a null value");
    }
    return Map.copyOf(map);
  }

  /**
   * Amounts are shown as the value divided by {@code divisor}, followed by {@code label}. {@code
   * abbr} (JSON {@code short}) is the short form of the label and {@code minor} the unit used below
   * one major unit; both are optional and null falls back to the label.
   */
  public record DisplayUnit(
      String label, long divisor, @JsonProperty("short") String abbr, Minor minor) {

    public DisplayUnit(String label, long divisor) {
      this(label, divisor, null, null);
    }

    /** The smaller unit: an amount below one major unit is shown as amount / {@code divisor}. */
    public record Minor(String label, @JsonProperty("short") String abbr, long divisor) {}
  }

  /** From bid {@code from} upward, a bid rises in steps of {@code step}. */
  public record IncrementStep(long from, long step) {}

  /**
   * Retention limits. The remaining fields are optional: {@code tagLimits} caps retentions per tag,
   * {@code slabs} lists the price of each retention pick per tag, {@code rtmFromSeason} and {@code
   * rtmCounterRaise} are unused (the single raise and the cards are fixed by the auction rules),
   * {@code defaultMode} ({@code fresh} or {@code continue}, absent reads as fresh) preselects the
   * schedule sheet, and {@code costMode} ({@code slab} or {@code custom}, absent reads as slab) is
   * the room's choice of how a retention is priced. Missing values read as empty or null.
   */
  public record Retention(
      int maxRetentions,
      int rtmCards,
      Map<String, Integer> tagLimits,
      List<Slab> slabs,
      Integer rtmFromSeason,
      Boolean rtmCounterRaise,
      String defaultMode,
      String costMode) {

    public static final String FRESH = "fresh";
    public static final String CONTINUE = "continue";
    public static final String SLAB = "slab";
    public static final String CUSTOM = "custom";

    public Retention(int maxRetentions, int rtmCards) {
      this(maxRetentions, rtmCards, null, null, null, null, null, null);
    }

    public Retention(
        int maxRetentions,
        int rtmCards,
        Map<String, Integer> tagLimits,
        List<Slab> slabs,
        Integer rtmFromSeason,
        Boolean rtmCounterRaise) {
      this(maxRetentions, rtmCards, tagLimits, slabs, rtmFromSeason, rtmCounterRaise, null, null);
    }

    public Retention {
      tagLimits = copyOf("retention.tagLimits", tagLimits);
      slabs = copyOf("retention.slabs", slabs);
    }

    /** The schedule mode a new schedule starts from. */
    public String mode() {
      return CONTINUE.equals(defaultMode) ? CONTINUE : FRESH;
    }

    /** True when each retention is priced by the Commissioner per player. */
    public boolean customCosts() {
      return CUSTOM.equals(costMode);
    }
  }

  /** The price of each successive retention pick of one tag, in the smallest currency unit. */
  public record Slab(String tag, List<Long> prices) {
    public Slab {
      prices = copyOf("slab prices", prices);
    }
  }
}
