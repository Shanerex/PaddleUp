package com.paddleup.packs.util;

import com.fasterxml.jackson.databind.JsonNode;
import com.paddleup.packs.dto.CareerFieldDto;
import com.paddleup.packs.dto.CareerFormatDto;
import com.paddleup.packs.dto.CareerGroupDto;
import com.paddleup.packs.dto.CareerPlayedDto;
import com.paddleup.packs.dto.CareerStatsBlockDto;
import com.paddleup.packs.exception.PackViolation;
import com.paddleup.packs.service.PackDisplayRules;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Reads the optional {@code careerStats} section of a pack: formats in priority order, groups of
 * fields in display order, the empty-state line, the panel heading and how games played are named.
 * Every problem is a {@code career-stats} violation whose message names the field, such as {@code
 * careerStats.groups[1].fields[0].id}; a broken block reads as absent.
 */
final class CareerStatsParser {

  static final String CHECK = "career-stats";
  static final int LABEL_MAX = 24;
  static final int FIELD_LABEL_MAX = 16;
  static final int EMPTY_STATE_MAX = 80;
  static final int HEADING_MAX = 40;
  static final int PLAYED_MAX = 24;
  static final String FORMAT_PLACEHOLDER = "{format}";
  static final String COUNT_PLACEHOLDER = "{n}";

  /** Ids appear in import column names joined by dots, so they stay lower-case words. */
  static final Pattern ID = Pattern.compile("[a-z0-9_]{1,24}");

  private static final Set<String> BLOCK_KEYS =
      Set.of("formats", "groups", "emptyState", "heading", "played");
  private static final Set<String> PLAYED_KEYS = Set.of("id", "one", "other");
  private static final Set<String> ID_LABEL_KEYS = Set.of("id", "label");
  private static final Set<String> GROUP_KEYS = Set.of("id", "label", "fields");

  private final String file;
  private final String packId;
  private final List<PackViolation> violations;
  private int problems;

  private CareerStatsParser(String file, String packId, List<PackViolation> violations) {
    this.file = file;
    this.packId = packId;
    this.violations = violations;
  }

  /** The block, or null when the section is absent or has any problem. */
  static CareerStatsBlockDto read(
      JsonNode root, String file, String packId, List<PackViolation> violations) {
    var node = root.get("careerStats");
    if (node == null || node.isNull()) {
      return null;
    }
    return new CareerStatsParser(file, packId, violations).block(node);
  }

  private CareerStatsBlockDto block(JsonNode node) {
    var at = "careerStats";
    if (!node.isObject()) {
      problem(at, "must be an object");
      return null;
    }
    unknownKeys(node, BLOCK_KEYS, at);
    var formats = formats(node.get("formats"));
    var groups = groups(node.get("groups"));
    var emptyState = text(node.get("emptyState"), at + ".emptyState", EMPTY_STATE_MAX);
    var heading = template(node.get("heading"), at + ".heading", HEADING_MAX, FORMAT_PLACEHOLDER);
    var played = played(node.get("played"), groups);
    return problems > 0
        ? null
        : new CareerStatsBlockDto(formats, groups, emptyState, heading, played);
  }

  /** Games played: its column id, which no group may share, and its singular and plural lines. */
  private CareerPlayedDto played(JsonNode node, List<CareerGroupDto> groups) {
    var at = "careerStats.played";
    if (node == null) {
      problem(at, "must be an object");
      return null;
    }
    if (!objectAt(node, at)) {
      return null;
    }
    unknownKeys(node, PLAYED_KEYS, at);
    var id = id(node.get("id"), at + ".id", new HashSet<>());
    if (id != null && groups.stream().anyMatch(g -> id.equals(g.id()))) {
      problem(at + ".id", "'" + id + "' is also a group id");
    }
    var one = template(node.get("one"), at + ".one", PLAYED_MAX, COUNT_PLACEHOLDER);
    var other = template(node.get("other"), at + ".other", PLAYED_MAX, COUNT_PLACEHOLDER);
    return new CareerPlayedDto(id, one, other);
  }

  /** Plain text that holds the placeholder once. */
  private String template(JsonNode node, String at, int max, String placeholder) {
    var value = text(node, at, max);
    if (value == null) {
      return null;
    }
    int first = value.indexOf(placeholder);
    if (first < 0 || first != value.lastIndexOf(placeholder)) {
      problem(at, "must hold " + placeholder + " once");
      return null;
    }
    return value;
  }

  private List<CareerFormatDto> formats(JsonNode node) {
    var at = "careerStats.formats";
    var out = new ArrayList<CareerFormatDto>();
    var ids = new HashSet<String>();
    for (int i : entries(node, at)) {
      var entry = node.get(i);
      var path = "%s[%d]".formatted(at, i);
      if (!objectAt(entry, path)) {
        continue;
      }
      unknownKeys(entry, ID_LABEL_KEYS, path);
      var id = id(entry.get("id"), path + ".id", ids);
      var label = text(entry.get("label"), path + ".label", LABEL_MAX);
      out.add(new CareerFormatDto(id, label));
    }
    return out;
  }

  private List<CareerGroupDto> groups(JsonNode node) {
    var at = "careerStats.groups";
    var out = new ArrayList<CareerGroupDto>();
    var ids = new HashSet<String>();
    for (int i : entries(node, at)) {
      var entry = node.get(i);
      var path = "%s[%d]".formatted(at, i);
      if (!objectAt(entry, path)) {
        continue;
      }
      unknownKeys(entry, GROUP_KEYS, path);
      var id = id(entry.get("id"), path + ".id", ids);
      var label = text(entry.get("label"), path + ".label", LABEL_MAX);
      out.add(new CareerGroupDto(id, label, fields(entry.get("fields"), path + ".fields")));
    }
    return out;
  }

  private List<CareerFieldDto> fields(JsonNode node, String at) {
    var out = new ArrayList<CareerFieldDto>();
    var ids = new HashSet<String>();
    for (int i : entries(node, at)) {
      var entry = node.get(i);
      var path = "%s[%d]".formatted(at, i);
      if (!objectAt(entry, path)) {
        continue;
      }
      unknownKeys(entry, ID_LABEL_KEYS, path);
      var id = id(entry.get("id"), path + ".id", ids);
      var label = text(entry.get("label"), path + ".label", FIELD_LABEL_MAX);
      out.add(new CareerFieldDto(id, label));
    }
    return out;
  }

  /** The indexes of a non-empty array; none, with a violation, when it is anything else. */
  private List<Integer> entries(JsonNode node, String at) {
    if (node == null || !node.isArray() || node.isEmpty()) {
      problem(at, "must be a non-empty array");
      return List.of();
    }
    var indexes = new ArrayList<Integer>();
    for (int i = 0; i < node.size(); i++) {
      indexes.add(i);
    }
    return indexes;
  }

  private boolean objectAt(JsonNode node, String at) {
    if (node.isObject()) {
      return true;
    }
    problem(at, "must be an object");
    return false;
  }

  private String id(JsonNode node, String at, Set<String> seen) {
    if (node == null || !node.isTextual() || !ID.matcher(node.asText()).matches()) {
      problem(at, "must be 1 to 24 characters from a-z, 0-9 and _");
      return null;
    }
    if (!seen.add(node.asText())) {
      problem(at, "'" + node.asText() + "' is used twice");
    }
    return node.asText();
  }

  private String text(JsonNode node, String at, int max) {
    if (node == null || !node.isTextual() || !PackDisplayRules.plainText(node.asText(), max)) {
      problem(at, "must be plain text of 1 to " + max + " characters");
      return null;
    }
    return node.asText().strip();
  }

  private void unknownKeys(JsonNode node, Set<String> known, String at) {
    node.fieldNames()
        .forEachRemaining(
            key -> {
              if (!known.contains(key)) {
                problem(at + "." + key, "is not a known key");
              }
            });
  }

  private void problem(String at, String message) {
    problems++;
    violations.add(new PackViolation(file, packId, CHECK, at + " " + message));
  }
}
