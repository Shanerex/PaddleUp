package com.paddleup.scoring.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Ranks franchises from the points they scored per match. Pure: no state, no clock, no I/O, so the
 * same inputs always give the same output. Ties share a rank (1,1,3) and list by franchise name; it
 * knows nothing about any sport.
 */
final class StandingsCalculator {

  /** How many of the latest scored matches the trend shows. */
  static final int TREND_SIZE = 6;

  /** A franchise to rank. */
  record Team(UUID id, String name) {}

  /**
   * One standings row. {@code movement} is the rank before the latest scored match minus the rank
   * now, so a positive value is a climb; null with fewer than two scored matches. {@code trend}
   * holds the points of the last {@link #TREND_SIZE} scored matches, oldest first.
   */
  record Row(
      UUID id,
      int rank,
      BigDecimal total,
      BigDecimal last,
      List<BigDecimal> trend,
      Integer movement) {}

  private StandingsCalculator() {}

  /**
   * The standings after the given scored matches.
   *
   * @param matches the scored matches in play order, each the points per franchise id (a franchise
   *     that is missing scored nothing)
   */
  static List<Row> standings(List<Team> teams, List<Map<UUID, BigDecimal>> matches) {
    Map<UUID, BigDecimal> totals = totals(teams, matches);
    Map<UUID, Integer> ranks = ranks(teams, totals);
    Map<UUID, Integer> before = null;
    if (matches.size() >= 2) {
      before = ranks(teams, totals(teams, matches.subList(0, matches.size() - 1)));
    }
    Map<UUID, BigDecimal> latest = matches.isEmpty() ? Map.of() : matches.get(matches.size() - 1);
    int from = Math.max(0, matches.size() - TREND_SIZE);

    List<Row> rows = new ArrayList<>();
    for (Team team : ordered(teams, totals)) {
      List<BigDecimal> trend = new ArrayList<>();
      for (Map<UUID, BigDecimal> match : matches.subList(from, matches.size())) {
        trend.add(points(match, team.id()));
      }
      rows.add(
          new Row(
              team.id(),
              ranks.get(team.id()),
              totals.get(team.id()),
              points(latest, team.id()),
              List.copyOf(trend),
              before == null ? null : before.get(team.id()) - ranks.get(team.id())));
    }
    return rows;
  }

  /** Each franchise's rank in one match alone, ties shared. */
  static Map<UUID, Integer> rankIn(List<Team> teams, Map<UUID, BigDecimal> match) {
    return ranks(teams, totals(teams, List.of(match)));
  }

  private static Map<UUID, BigDecimal> totals(
      List<Team> teams, List<Map<UUID, BigDecimal>> matches) {
    Map<UUID, BigDecimal> totals = new HashMap<>();
    for (Team team : teams) {
      BigDecimal sum = BigDecimal.ZERO;
      for (Map<UUID, BigDecimal> match : matches) {
        sum = sum.add(points(match, team.id()));
      }
      totals.put(team.id(), sum);
    }
    return totals;
  }

  private static BigDecimal points(Map<UUID, BigDecimal> match, UUID id) {
    BigDecimal value = match.get(id);
    return value == null ? BigDecimal.ZERO : value;
  }

  /** Best total first, then by name, then by id so the order never depends on input order. */
  private static List<Team> ordered(List<Team> teams, Map<UUID, BigDecimal> totals) {
    return teams.stream()
        .sorted(
            Comparator.comparing((Team t) -> totals.get(t.id()), Comparator.reverseOrder())
                .thenComparing(Team::name, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(Team::name)
                .thenComparing(Team::id))
        .toList();
  }

  /** Competition ranking: equal totals share the rank of the first of them. */
  private static Map<UUID, Integer> ranks(List<Team> teams, Map<UUID, BigDecimal> totals) {
    Map<UUID, Integer> ranks = new HashMap<>();
    BigDecimal previous = null;
    int rank = 0;
    int position = 0;
    for (Team team : ordered(teams, totals)) {
      position++;
      BigDecimal total = totals.get(team.id());
      if (previous == null || total.compareTo(previous) != 0) {
        rank = position;
        previous = total;
      }
      ranks.put(team.id(), rank);
    }
    return ranks;
  }
}
