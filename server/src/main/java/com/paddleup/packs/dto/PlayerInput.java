package com.paddleup.packs.dto;

import java.util.List;
import java.util.Map;

/**
 * A player as typed or read from a file, before any rule is applied. The base price is raw text so
 * the rules decide what a bad number means. {@code career} holds the optional career-stat cells by
 * dotted path: {@code <format>.matches} or {@code <format>.<group>.<field>}; blank cells are
 * absent.
 */
public record PlayerInput(
    String name,
    String country,
    String role,
    List<String> tags,
    String basePrice,
    String set,
    String providerId,
    Map<String, String> career) {

  /** A player with no career stats columns. */
  public PlayerInput(
      String name,
      String country,
      String role,
      List<String> tags,
      String basePrice,
      String set,
      String providerId) {
    this(name, country, role, tags, basePrice, set, providerId, Map.of());
  }

  public PlayerInput {
    career =
        career == null
            ? Map.of()
            : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(career));
    tags =
        tags == null
            ? List.of()
            : java.util.Collections.unmodifiableList(new java.util.ArrayList<>(tags));
  }
}
