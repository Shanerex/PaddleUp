package com.paddleup.packs.adapter.cricketdata;

import com.fasterxml.jackson.databind.JsonNode;
import com.paddleup.packs.dto.FixtureDto;
import com.paddleup.packs.dto.StatLineDto;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.packs.exception.AdapterCallException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Pure mapping from the provider's JSON to the pack's stat schema. A stat the provider does not
 * supply for a player is left out, never 0, so manual entry can fill it. Players are keyed by the
 * provider's own player id. Stateless; it makes no call and holds no key.
 *
 * <p>Known gap: the scorecard carries no squad or XI list, so a player who neither bats, bowls nor
 * fields in the match gets no line (and no in-playing-xi). Manual entry covers it; see the decision
 * record. {@code in-playing-xi} is set only for a player seen in a batting or bowling row: a {@code
 * catching} row also lists substitute fielders, so a player seen only there keeps the fielding
 * stats but no in-playing-xi, which manual entry can fill.
 */
final class CricketdataScorecardMapper {

  private static final String UNREADABLE = "provider answer could not be read";

  private CricketdataScorecardMapper() {}

  /** One player's stats while the scorecard is read. */
  private static final class Acc {
    final Map<String, BigDecimal> stats = new LinkedHashMap<>();
    final Map<String, Integer> wicketsByType = new LinkedHashMap<>();

    /** Seen in a batting or bowling row, so certainly in the playing XI. */
    boolean played;

    void put(String stat, Optional<BigDecimal> value) {
      value.ifPresent(v -> stats.putIfAbsent(stat, v));
    }
  }

  /**
   * The stat sheet of one match from a {@code match_scorecard} answer. A match that is not ended,
   * or a scorecard the provider does not have yet, gives a sheet that is not completed.
   *
   * @throws AdapterCallException retryable for a transient rate limit, quota-exhausted for the
   *     provider's daily quota answer, otherwise not retryable
   */
  static StatSheetDto map(String matchId, JsonNode body) {
    if (body == null || !body.isObject()) {
      throw unreadable();
    }
    String status = body.path("status").asText("");
    if (!"success".equals(status)) {
      String reason = body.path("reason").asText("").toLowerCase(Locale.ROOT);
      if (reason.contains("not found")) {
        return new StatSheetDto(matchId, List.of(), false, null);
      }
      throw failure(reason);
    }
    JsonNode data = body.get("data");
    if (data == null || !data.isObject() || !data.path("matchEnded").isBoolean()) {
      throw unreadable();
    }
    if (!data.get("matchEnded").asBoolean()) {
      return new StatSheetDto(matchId, List.of(), false, null);
    }
    JsonNode innings = data.get("scorecard");
    if (innings == null || !innings.isArray()) {
      throw unreadable();
    }

    Map<String, Acc> players = new LinkedHashMap<>();
    for (JsonNode inning : innings) {
      for (JsonNode row : inning.path("batting")) {
        batting(row, players);
      }
    }
    for (JsonNode inning : innings) {
      for (JsonNode row : inning.path("bowling")) {
        bowling(row, players);
      }
      for (JsonNode row : inning.path("catching")) {
        fielding(row, players);
      }
    }

    List<StatLineDto> lines = new ArrayList<>();
    for (var entry : players.entrySet()) {
      Acc acc = entry.getValue();
      if (acc.played) {
        acc.stats.put("in-playing-xi", BigDecimal.ONE);
      }
      if (acc.stats.isEmpty()) {
        continue;
      }
      Map<String, Map<String, Integer>> events = new LinkedHashMap<>();
      if (!acc.wicketsByType.isEmpty() && acc.stats.containsKey("wickets")) {
        events.put("wickets", acc.wicketsByType);
      }
      lines.add(new StatLineDto(entry.getKey(), acc.stats, events));
    }
    return new StatSheetDto(matchId, lines, true, null);
  }

  private static void batting(JsonNode row, Map<String, Acc> players) {
    Optional<Acc> batter = player(row.path("batsman"), players);
    if (batter.isEmpty()) {
      return;
    }
    Acc acc = batter.get();
    acc.played = true;
    Optional<BigDecimal> runs = number(row, "r");
    acc.put("runs", runs);
    acc.put("balls-faced", number(row, "b"));
    acc.put("fours", number(row, "4s"));
    acc.put("sixes", number(row, "6s"));
    acc.put("strike-rate", number(row, "sr"));
    if (runs.isPresent()) {
      boolean dismissed = !row.path("dismissal").asText("").isBlank();
      acc.put(
          "duck",
          Optional.of(dismissed && runs.get().signum() == 0 ? BigDecimal.ONE : BigDecimal.ZERO));
    }
    String type = wicketType(row.path("dismissal").asText(""));
    Optional<Acc> bowler = player(row.path("bowler"), players);
    if (type != null && bowler.isPresent()) {
      bowler.get().wicketsByType.merge(type, 1, Integer::sum);
    }
  }

  private static void bowling(JsonNode row, Map<String, Acc> players) {
    Optional<Acc> bowler = player(row.path("bowler"), players);
    if (bowler.isEmpty()) {
      return;
    }
    Acc acc = bowler.get();
    acc.played = true;
    acc.put("balls-bowled", number(row, "o").map(CricketdataScorecardMapper::balls));
    acc.put("runs-conceded", number(row, "r"));
    acc.put("wickets", number(row, "w"));
    acc.put("maidens", number(row, "m"));
    acc.put("economy", number(row, "eco"));
  }

  private static void fielding(JsonNode row, Map<String, Acc> players) {
    Optional<Acc> fielder = player(row.path("catcher"), players);
    if (fielder.isEmpty()) {
      return;
    }
    Acc acc = fielder.get();
    Optional<BigDecimal> caught = number(row, "catch");
    Optional<BigDecimal> caughtAndBowled = number(row, "cb");
    if (caught.isPresent() || caughtAndBowled.isPresent()) {
      acc.put(
          "catches",
          Optional.of(caught.orElse(BigDecimal.ZERO).add(caughtAndBowled.orElse(BigDecimal.ZERO))));
    }
    acc.put("stumpings", number(row, "stumped"));
    acc.put("run-outs", number(row, "runout"));
  }

  /** The accumulator of the player a row names, created on first sight; empty without an id. */
  private static Optional<Acc> player(JsonNode who, Map<String, Acc> players) {
    String id = who.path("id").asText("");
    if (id.isBlank()) {
      return Optional.empty();
    }
    return Optional.of(players.computeIfAbsent(id, k -> new Acc()));
  }

  private static Optional<BigDecimal> number(JsonNode row, String field) {
    JsonNode v = row.get(field);
    if (v == null || !v.isNumber()) {
      return Optional.empty();
    }
    return Optional.of(v.decimalValue());
  }

  /** Overs as the provider writes them (3.4 is three overs and four balls) to balls. */
  private static BigDecimal balls(BigDecimal overs) {
    BigDecimal whole = overs.setScale(0, RoundingMode.DOWN);
    BigDecimal part = overs.subtract(whole).movePointRight(1).setScale(0, RoundingMode.HALF_UP);
    return whole.multiply(BigDecimal.valueOf(6)).add(part);
  }

  /** The wicket event type of a dismissal the bowler is credited with, else null. */
  private static String wicketType(String dismissal) {
    return switch (dismissal.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "")) {
      case "bowled" -> "bowled";
      case "lbw" -> "lbw";
      case "catch", "caught", "cb" -> "caught";
      case "stumped", "stumping" -> "stumped";
      case "hitwicket" -> "hit-wicket";
      default -> null;
    };
  }

  /** Fixtures of a {@code matches} answer that start within {@code [from, to)}. */
  static List<FixtureDto> fixtures(JsonNode body, Instant from, Instant to) {
    if (body == null || !body.isObject()) {
      throw unreadable();
    }
    if (!"success".equals(body.path("status").asText(""))) {
      throw failure(body.path("reason").asText("").toLowerCase(Locale.ROOT));
    }
    JsonNode data = body.get("data");
    if (data == null || !data.isArray()) {
      throw unreadable();
    }
    List<FixtureDto> out = new ArrayList<>();
    for (JsonNode m : data) {
      String id = m.path("id").asText("");
      Instant starts = start(m.path("dateTimeGMT").asText(""));
      if (id.isBlank() || starts == null || starts.isBefore(from) || !starts.isBefore(to)) {
        continue;
      }
      List<String> teams = new ArrayList<>();
      m.path("teams").forEach(t -> teams.add(t.asText()));
      String status =
          m.path("matchEnded").asBoolean(false)
              ? "completed"
              : m.path("matchStarted").asBoolean(false) ? "live" : "scheduled";
      out.add(new FixtureDto(id, starts, teams, status));
    }
    return out;
  }

  private static Instant start(String text) {
    try {
      return LocalDateTime.parse(text).toInstant(ZoneOffset.UTC);
    } catch (DateTimeParseException e) {
      return null;
    }
  }

  /**
   * A {@code status: failure} answer: the provider's daily quota answer ("hits today exceeded hits
   * limit") is its own non-retryable outcome, as nothing more can be fetched today; a "too many
   * requests" answer is a transient rate limit and retries; anything else does not retry.
   */
  private static AdapterCallException failure(String reason) {
    // The transient rate limit is checked first: its text may also say "limit".
    if (reason.contains("too many")) {
      return new AdapterCallException(true, "provider rate limit reached");
    }
    if (reason.contains("hits") || reason.contains("limit")) {
      return AdapterCallException.quotaExhausted("provider daily quota reached");
    }
    return new AdapterCallException(false, "provider refused the request");
  }

  private static AdapterCallException unreadable() {
    return new AdapterCallException(false, UNREADABLE);
  }
}
