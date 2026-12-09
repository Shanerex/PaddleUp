package com.paddleup.auction.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * The retention rules and previous squads frozen into the {@code scheduled} event of a Continue
 * schedule, so a later room edit changes nothing. Tags, limits, slabs and costs all come from the
 * room's Sport Pack and config; nothing here names one. {@code players} carries the cards the
 * retention page shows, since the lot cards are only built at go-live.
 */
public record RetentionSnapshot(
    int maxRetentions,
    Map<String, Integer> tagLimits,
    String costMode,
    List<Slab> slabs,
    long purse,
    List<Player> players) {

  public static final String CUSTOM = "custom";

  /** The price of each successive retention pick of one tag. */
  public record Slab(String tag, List<Long> prices) {
    public Slab {
      prices = List.copyOf(prices);
    }
  }

  /** A previous-squad player; {@code customCost} is null in slab mode. */
  public record Player(
      UUID id,
      UUID franchiseId,
      String name,
      String country,
      String role,
      List<String> tags,
      Long customCost) {
    public Player {
      tags = List.copyOf(tags);
    }
  }

  public RetentionSnapshot {
    // Sorted: jsonb does not keep key order, so live state and replay must agree.
    tagLimits = Collections.unmodifiableMap(new TreeMap<>(tagLimits));
    slabs = List.copyOf(slabs);
    players = List.copyOf(players);
  }

  public boolean custom() {
    return CUSTOM.equals(costMode);
  }

  public Optional<Player> player(UUID id) {
    return players.stream().filter(p -> p.id().equals(id)).findFirst();
  }

  /** The franchises that hold a previous squad, in first-seen order. */
  public List<UUID> franchises() {
    return players.stream().map(Player::franchiseId).distinct().toList();
  }

  public Map<String, Object> toPayload() {
    var out = new LinkedHashMap<String, Object>();
    out.put("maxRetentions", maxRetentions);
    out.put("tagLimits", new LinkedHashMap<String, Object>(tagLimits));
    out.put("costMode", costMode);
    out.put(
        "slabs",
        slabs.stream()
            .map(s -> Map.<String, Object>of("tag", s.tag(), "prices", s.prices()))
            .toList());
    out.put("purse", purse);
    List<Object> list = new ArrayList<>();
    for (Player p : players) {
      var m = new LinkedHashMap<String, Object>();
      m.put("id", p.id().toString());
      m.put("franchise", p.franchiseId().toString());
      m.put("name", p.name());
      m.put("country", p.country());
      m.put("role", p.role());
      m.put("tags", p.tags());
      if (p.customCost() != null) {
        m.put("cost", p.customCost());
      }
      list.add(m);
    }
    out.put("players", list);
    return out;
  }

  /** Reads a snapshot back from an event payload; a malformed entry is skipped, never thrown. */
  public static RetentionSnapshot fromPayload(Map<?, ?> payload) {
    Map<String, Integer> limits = new TreeMap<>();
    if (payload.get("tagLimits") instanceof Map<?, ?> m) {
      m.forEach(
          (k, v) -> {
            if (k != null && v instanceof Number n) {
              limits.put(String.valueOf(k), n.intValue());
            }
          });
    }
    List<Slab> slabs = new ArrayList<>();
    if (payload.get("slabs") instanceof List<?> list) {
      for (Object item : list) {
        if (item instanceof Map<?, ?> s && s.get("prices") instanceof List<?> prices) {
          slabs.add(
              new Slab(
                  String.valueOf(s.get("tag")),
                  prices.stream()
                      .filter(x -> x instanceof Number)
                      .map(x -> ((Number) x).longValue())
                      .toList()));
        }
      }
    }
    List<Player> players = new ArrayList<>();
    if (payload.get("players") instanceof List<?> list) {
      for (Object item : list) {
        if (item instanceof Map<?, ?> p) {
          List<String> tags =
              p.get("tags") instanceof List<?> t
                  ? t.stream().map(String::valueOf).toList()
                  : List.of();
          players.add(
              new Player(
                  UUID.fromString(String.valueOf(p.get("id"))),
                  UUID.fromString(String.valueOf(p.get("franchise"))),
                  String.valueOf(p.get("name")),
                  String.valueOf(p.get("country")),
                  String.valueOf(p.get("role")),
                  tags,
                  p.get("cost") instanceof Number n ? n.longValue() : null));
        }
      }
    }
    return new RetentionSnapshot(
        payload.get("maxRetentions") instanceof Number n ? n.intValue() : 0,
        limits,
        String.valueOf(payload.get("costMode")),
        slabs,
        payload.get("purse") instanceof Number n ? n.longValue() : 0,
        players);
  }
}
