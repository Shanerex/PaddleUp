package com.paddleup.packs.service;

import com.paddleup.accounts.service.DisplayNameSanitiser;
import com.paddleup.packs.dto.CareerGroupDto;
import com.paddleup.packs.dto.CareerRecordDto;
import com.paddleup.packs.dto.CareerStatsBlockDto;
import com.paddleup.packs.dto.FieldError;
import com.paddleup.packs.dto.PackDto;
import com.paddleup.packs.dto.PlayerInput;
import com.paddleup.packs.dto.RoleDto;
import com.paddleup.packs.dto.TagDto;
import com.paddleup.packs.dto.ValidPlayer;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The rules one player row must meet, shared by the dataset import and by a Commissioner's edit of
 * a room's copy. Pure: it reads the role keys, tag keys and price rule it was built with and
 * nothing else. Text is sanitised before it is measured.
 */
public final class PlayerRowRules {

  public static final int NAME_MAX = 60;
  public static final int COUNTRY_MAX = 40;
  public static final int SET_MAX = 40;
  public static final int PROVIDER_ID_MAX = 64;
  public static final int TAGS_MAX = 10;

  private static final int VALUE_SHOWN_MAX = 60;
  private static final int RAW_TEXT_MAX = 200;
  private static final Pattern PROVIDER_ID = Pattern.compile("[A-Za-z0-9._:-]+");
  private static final Pattern WHOLE_NUMBER = Pattern.compile("-?\\d{1,18}");

  /** The most characters a career stat value may have, such as {@code 1,412} or {@code 4/19}. */
  public static final int CAREER_VALUE_MAX = 12;

  private static final int CAREER_PLAYED_MAX = 9999;
  private static final Pattern CAREER_VALUE = Pattern.compile("[0-9A-Za-z.,*/+\\-]+");

  /** A whole number; a JSON number such as {@code 41.0} arrives with its zero fraction. */
  private static final Pattern CAREER_PLAYED = Pattern.compile("(\\d{1,4})(?:\\.0+)?");

  /** The outcome for one row: its errors, or the cleaned player when there are none. */
  public record Result(List<FieldError> errors, ValidPlayer player) {
    public boolean valid() {
      return errors.isEmpty();
    }
  }

  private final Set<String> roleKeys;
  private final Set<String> tagKeys;
  private final PriceRule price;
  private final String packName;
  private final CareerStatsBlockDto careerStats;

  /** The rules for an import: every preset of the pack must accept the price. */
  public static PlayerRowRules forPack(PackDto pack) {
    return new PlayerRowRules(
        pack.roles().stream().map(RoleDto::id).collect(Collectors.toCollection(LinkedHashSet::new)),
        pack.tags().stream().map(TagDto::id).collect(Collectors.toCollection(LinkedHashSet::new)),
        PriceRule.ofPack(pack),
        pack.display().name() == null || pack.display().name().isBlank()
            ? pack.id()
            : pack.display().name(),
        pack.careerStats());
  }

  public PlayerRowRules(
      Set<String> roleKeys, Set<String> tagKeys, PriceRule price, String packName) {
    this(roleKeys, tagKeys, price, packName, null);
  }

  private PlayerRowRules(
      Set<String> roleKeys,
      Set<String> tagKeys,
      PriceRule price,
      String packName,
      CareerStatsBlockDto careerStats) {
    this.roleKeys = new LinkedHashSet<>(roleKeys);
    this.tagKeys = new LinkedHashSet<>(tagKeys);
    this.price = price;
    this.packName = packName;
    this.careerStats = careerStats;
  }

  public Result check(PlayerInput row) {
    var errors = new ArrayList<FieldError>();
    String name = text("name", row.name(), NAME_MAX, errors);
    String country = text("country", row.country(), COUNTRY_MAX, errors);
    String set = text("set", row.set(), SET_MAX, errors);
    String role = role(row.role(), errors);
    List<String> tags = tags(row.tags(), errors);
    long basePrice = price(row.basePrice(), errors);
    String providerId = providerId(row.providerId(), errors);
    Map<String, CareerRecordDto> career = career(row.career(), errors);
    if (!errors.isEmpty()) {
      return new Result(List.copyOf(errors), null);
    }
    return new Result(
        List.of(), new ValidPlayer(name, country, role, tags, basePrice, set, providerId, career));
  }

  /**
   * Career cells by dotted path to one record per format, formats in pack order and groups and
   * fields in the pack's order. Each cell the pack does not declare, or whose value cannot be kept,
   * is an error on the column {@code career.<path>}.
   */
  private Map<String, CareerRecordDto> career(Map<String, String> cells, List<FieldError> errors) {
    if (cells.isEmpty()) {
      return Map.of();
    }
    if (careerStats == null) {
      cells.forEach(
          (path, value) ->
              errors.add(
                  error(
                      path.equals(PlayerInput.CAREER_NOT_OBJECT) ? "career" : "career." + path,
                      value,
                      packName + " has no career stats.")));
      return Map.of();
    }
    var played = new LinkedHashMap<String, Integer>();
    var values = new LinkedHashMap<String, Map<String, Map<String, String>>>();
    for (var cell : cells.entrySet()) {
      String path = cell.getKey();
      String[] parts = path.split("\\.", -1);
      String column = "career." + path;
      String raw = cell.getValue();
      if (path.equals(PlayerInput.CAREER_NOT_OBJECT)) {
        errors.add(error("career", raw, "Must be an object of career stats by format."));
        continue;
      }
      if (raw == null) {
        errors.add(error(column, null, "Must be text or a number."));
        continue;
      }
      if (parts.length < 2 || parts.length > 3) {
        errors.add(error(column, raw, "Not a career column."));
        continue;
      }
      String format = parts[0];
      if (careerStats.formats().stream().noneMatch(f -> f.id().equals(format))) {
        errors.add(
            error(
                column,
                raw,
                "Not a " + packName + " career format. Use " + oneOf(careerFormatIds()) + "."));
        continue;
      }
      if (parts.length == 2) {
        if (!careerStats.played().id().equals(parts[1])) {
          errors.add(error(column, raw, "Not a career column."));
        } else {
          var text = CAREER_PLAYED.matcher(raw.trim());
          if (!text.matches()) {
            errors.add(
                error(
                    column,
                    raw,
                    "Games played must be a whole number up to " + CAREER_PLAYED_MAX + "."));
          } else {
            played.put(format, Integer.parseInt(text.group(1)));
          }
        }
        continue;
      }
      CareerGroupDto group =
          careerStats.groups().stream()
              .filter(g -> g.id().equals(parts[1]))
              .findFirst()
              .orElse(null);
      if (group == null) {
        errors.add(
            error(
                column,
                raw,
                "Not a " + packName + " stat group. Use " + oneOf(careerGroupIds()) + "."));
        continue;
      }
      if (group.fields().stream().noneMatch(f -> f.id().equals(parts[2]))) {
        errors.add(
            error(
                column,
                raw,
                "Not a "
                    + packName
                    + " "
                    + group.id()
                    + " field. Use "
                    + oneOf(
                        group.fields().stream()
                            .map(f -> f.id())
                            .collect(Collectors.toCollection(LinkedHashSet::new)))
                    + "."));
        continue;
      }
      String text = raw.trim();
      if (text.isEmpty()
          || text.length() > CAREER_VALUE_MAX
          || !CAREER_VALUE.matcher(text).matches()) {
        errors.add(
            error(
                column,
                raw,
                "Must be at most "
                    + CAREER_VALUE_MAX
                    + " characters: letters or digits, and . , * / + -"));
        continue;
      }
      values
          .computeIfAbsent(format, f -> new LinkedHashMap<>())
          .computeIfAbsent(group.id(), g -> new LinkedHashMap<>())
          .put(parts[2], text);
    }
    // A card shows a format only for its values, so games played alone would never be seen.
    played.forEach(
        (format, games) -> {
          if (!values.containsKey(format)) {
            String column = "career." + format + "." + careerStats.played().id();
            errors.add(
                error(
                    column,
                    String.valueOf(games),
                    "Needs at least one stat value for " + format + " as well."));
          }
        });
    var records = new LinkedHashMap<String, CareerRecordDto>();
    for (var format : careerStats.formats()) {
      var groups = new LinkedHashMap<String, Map<String, String>>();
      for (var group : careerStats.groups()) {
        var kept = values.getOrDefault(format.id(), Map.of()).get(group.id());
        if (kept == null) {
          continue;
        }
        var ordered = new LinkedHashMap<String, String>();
        group.fields().stream()
            .filter(f -> kept.containsKey(f.id()))
            .forEach(f -> ordered.put(f.id(), kept.get(f.id())));
        groups.put(group.id(), ordered);
      }
      Integer games = played.get(format.id());
      if (games != null || !groups.isEmpty()) {
        records.put(format.id(), new CareerRecordDto(games, groups));
      }
    }
    return records;
  }

  private Set<String> careerFormatIds() {
    return careerStats.formats().stream()
        .map(f -> f.id())
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  private Set<String> careerGroupIds() {
    return careerStats.groups().stream()
        .map(g -> g.id())
        .collect(Collectors.toCollection(LinkedHashSet::new));
  }

  /** "A, B or C" in the order the pack lists them. */
  private static String oneOf(Set<String> keys) {
    List<String> list = List.copyOf(keys);
    if (list.size() <= 1) {
      return String.join("", list);
    }
    return String.join(", ", list.subList(0, list.size() - 1)) + " or " + list.get(list.size() - 1);
  }

  private static String text(String field, String raw, int max, List<FieldError> errors) {
    if (raw == null || raw.isBlank()) {
      errors.add(error(field, raw, "Required."));
      return null;
    }
    if (raw.length() > RAW_TEXT_MAX) {
      errors.add(error(field, raw, "Must be at most " + max + " characters."));
      return null;
    }
    String clean = DisplayNameSanitiser.sanitise(raw);
    int length = clean.codePointCount(0, clean.length());
    if (length == 0) {
      errors.add(error(field, raw, "Required."));
      return null;
    }
    if (length > max) {
      errors.add(error(field, raw, "Must be at most " + max + " characters."));
      return null;
    }
    return clean;
  }

  private String role(String raw, List<FieldError> errors) {
    String role = raw == null ? "" : raw.trim();
    if (role.isEmpty()) {
      errors.add(error("role", raw, "Required."));
      return null;
    }
    if (!roleKeys.contains(role)) {
      errors.add(error("role", role, "Not a " + packName + " role. Use " + oneOf(roleKeys) + "."));
      return null;
    }
    return role;
  }

  private List<String> tags(List<String> raw, List<FieldError> errors) {
    var clean = new ArrayList<String>();
    var seen = new HashSet<String>();
    boolean ok = true;
    if (raw.size() > TAGS_MAX) {
      errors.add(error("tags", String.join(";", raw), "At most " + TAGS_MAX + " tags."));
      return null;
    }
    for (String tag : raw) {
      String t = tag == null ? "" : tag.trim();
      if (t.isEmpty()) {
        continue;
      }
      if (!tagKeys.contains(t)) {
        errors.add(error("tags", t, "\"" + t + "\" is not a " + packName + " tag."));
        ok = false;
      } else if (!seen.add(t)) {
        errors.add(error("tags", t, "Listed twice."));
        ok = false;
      } else {
        clean.add(t);
      }
    }
    return ok ? clean : null;
  }

  private long price(String raw, List<FieldError> errors) {
    String text = raw == null ? "" : raw.trim();
    if (text.isEmpty()) {
      errors.add(error("base_price", raw, "Base price is required."));
      return 0;
    }
    if (!WHOLE_NUMBER.matcher(text).matches()) {
      errors.add(error("base_price", text, "Base price must be a whole number."));
      return 0;
    }
    long value = Long.parseLong(text);
    if (value <= 0) {
      errors.add(error("base_price", text, "Base price must be above zero."));
      return 0;
    }
    if (!price.accepts(value)) {
      errors.add(error("base_price", text, "That base price isn't allowed in " + packName + "."));
      return 0;
    }
    return value;
  }

  private static String providerId(String raw, List<FieldError> errors) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String id = raw.trim();
    if (id.length() > PROVIDER_ID_MAX || !PROVIDER_ID.matcher(id).matches()) {
      errors.add(
          error(
              "provider_id",
              id,
              "Up to "
                  + PROVIDER_ID_MAX
                  + " letters, digits, dots, colons, dashes or underscores."));
      return null;
    }
    return id;
  }

  private static FieldError error(String field, String value, String message) {
    String shown = value == null ? "" : value;
    if (shown.length() > VALUE_SHOWN_MAX) {
      shown = shown.substring(0, VALUE_SHOWN_MAX) + "...";
    }
    return new FieldError(field, shown, message);
  }
}
