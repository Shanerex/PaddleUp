package com.paddleup.scoring.service;

import com.paddleup.packs.dto.StatDto;
import com.paddleup.packs.dto.StatLineDto;
import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.packs.service.PackService;
import com.paddleup.packs.service.SeasonDatasetService;
import com.paddleup.scoring.dto.ProviderStatLineDto;
import com.paddleup.scoring.model.HeldRow;
import com.paddleup.scoring.model.IngestAlert;
import com.paddleup.scoring.model.IngestRunMatch;
import com.paddleup.scoring.model.MatchState;
import com.paddleup.scoring.model.ProviderValue;
import com.paddleup.scoring.repository.IngestAlertRepository;
import com.paddleup.scoring.repository.IngestStateRepository;
import com.paddleup.scoring.repository.MatchStatsRepository;
import com.paddleup.scoring.util.ProviderLineValidator;
import com.paddleup.scoring.util.StoredJson;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Applies one fetched match to a dataset, in one transaction. It takes the match lock, maps each
 * provider player (an admin map first, then the dataset's provider id), holds back what cannot be
 * scored (an unmapped player, a line that fails the pack's vocabulary and limits) raw with one
 * alert, diffs the rest against the stored provider values and, only when they differ, writes them
 * and recomputes every room on the dataset. A throw rolls back this match only. Manual overrides
 * are never touched: the effective stat still lets a manual value beat the provider's.
 */
@Service
class MatchApplier {

  static final String UNMAPPED_PLAYER = "unmapped_player";
  static final String DUPLICATE_PLAYER = "duplicate_player";
  static final String ROW_TOO_LARGE = "row_too_large";

  /**
   * Most bytes a held row may take as the database stores it (the check allows 16,384); the rest is
   * headroom for how jsonb prints numbers.
   */
  private static final int RAW_MAX_BYTES = 12_000;

  private static final int PLAYER_ID_MAX = 128;
  private static final int TEXT_MAX = 200;

  /** The result for the match and how many rows it holds back. */
  record Applied(IngestRunMatch.Result result, int held) {}

  private final MatchStatsService matchStats;
  private final MatchStatsRepository stats;
  private final IngestStateRepository states;
  private final IngestAlertRepository alerts;
  private final SeasonDatasetService seasons;
  private final PackService packs;
  private final StoredJson json;
  private final Clock clock;

  MatchApplier(
      MatchStatsService matchStats,
      MatchStatsRepository stats,
      IngestStateRepository states,
      IngestAlertRepository alerts,
      SeasonDatasetService seasons,
      PackService packs,
      com.fasterxml.jackson.databind.ObjectMapper mapper,
      Clock clock) {
    this.matchStats = matchStats;
    this.stats = stats;
    this.states = states;
    this.alerts = alerts;
    this.seasons = seasons;
    this.packs = packs;
    this.json = new StoredJson(mapper);
    this.clock = clock;
  }

  /**
   * Applies a completed sheet whose player ids are already the provider's canonical ids; see the
   * class comment.
   */
  @Transactional
  Applied apply(UUID datasetId, String matchId, StatSheetDto sheet, UUID runId) {
    states.lockMatch(datasetId, matchId);
    Instant now = clock.instant();
    List<StatDto> schema = schemaOf(datasetId);
    Map<String, UUID> index = seasons.providerIndex(datasetId);
    Map<String, UUID> maps = alerts.maps(datasetId);

    Map<UUID, ProviderStatLineDto> incoming = new LinkedHashMap<>();
    Set<String> held = new HashSet<>();
    for (StatLineDto line : sheet.lines()) {
      String provider = line.playerId();
      String key = key(provider);
      UUID seasonPlayer = maps.get(key);
      if (seasonPlayer == null) {
        seasonPlayer = index.get(provider);
      }
      if (seasonPlayer == null) {
        hold(datasetId, matchId, line, IngestAlert.Kind.UNMAPPED, UNMAPPED_PLAYER, null, now);
        held.add(key);
        continue;
      }
      var verdict = ProviderLineValidator.check(schema, line);
      if (!verdict.valid()) {
        hold(
            datasetId,
            matchId,
            line,
            IngestAlert.Kind.INVALID_ROW,
            verdict.reason(),
            verdict.field(),
            now);
        held.add(key);
      } else if (incoming.containsKey(seasonPlayer)) {
        hold(datasetId, matchId, line, IngestAlert.Kind.INVALID_ROW, DUPLICATE_PLAYER, null, now);
        held.add(key);
      } else {
        incoming.put(seasonPlayer, verdict.toLine(seasonPlayer));
      }
    }
    // Only a player this sheet carries and now scores loses its held row; one the sheet lacks keeps
    // it.
    Set<String> resolved = new HashSet<>();
    for (StatLineDto line : sheet.lines()) {
      String key = key(line.playerId());
      if (!held.contains(key)) {
        resolved.add(key);
      }
    }
    // Alerts whose last held row just went are settled: the provider fixed the row, or the player
    // is mapped now.
    alerts.resolveSettled(alerts.deleteHeldOf(datasetId, matchId, resolved), false, now);

    // A player this sheet lacks, or holds back, keeps the values stored before: a weaker refetch
    // never erases what was applied.
    List<ProviderValue> stored = stats.providerValues(datasetId, matchId);
    Map<UUID, ProviderStatLineDto> merged = linesOf(stored);
    merged.putAll(incoming);
    List<ProviderStatLineDto> all = List.copyOf(merged.values());
    IngestRunMatch.Result result = IngestRunMatch.Result.UNCHANGED;
    if (!sameValues(stored, MatchStatsService.providerValues(all))) {
      matchStats.putProviderStats(datasetId, matchId, all);
      result = IngestRunMatch.Result.APPLIED;
    }
    // Without a provider finish time, the match's own start stands in (never the apply time), so
    // the nightly refetch window follows the match and not when it was first ingested.
    Instant completedAt =
        sheet.completedAt() != null
            ? sheet.completedAt()
            : states
                .find(datasetId, matchId)
                .map(MatchState::completedAt)
                .or(() -> stats.matchStart(datasetId, matchId))
                .orElse(now);
    states.upsert(datasetId, matchId, MatchState.Status.APPLIED, completedAt, runId, false);
    return new Applied(result, held.size());
  }

  /**
   * After an admin maps a provider player: scores that player's held rows in every match that holds
   * one, keeping every other stored value. A row that still fails validation stays held, and so
   * does one whose dataset player already has a line in that match (the same duplicate rule as
   * {@link #apply}). Returns how many matches changed.
   *
   * <p>Every match lock is taken first, in match order, before any write: a write recomputes the
   * rooms and takes their rule rows, and a run applying one of these matches holds its match lock
   * while it waits for those rows, so locking one match at a time between recomputes could deadlock
   * with it.
   */
  @Transactional
  int applyMapped(UUID datasetId, String providerPlayerId, UUID seasonPlayerId) {
    List<StatDto> schema = schemaOf(datasetId);
    Instant now = clock.instant();
    alerts.heldRowsOfPlayer(datasetId, providerPlayerId).stream()
        .map(HeldRow::matchId)
        .distinct()
        .sorted()
        .forEach(matchId -> states.lockMatch(datasetId, matchId));
    int changed = 0;
    // Read again under the locks: a run may have released or changed a row while this waited.
    for (HeldRow row : alerts.heldRowsOfPlayer(datasetId, providerPlayerId)) {
      if (isTruncated(row.raw())) {
        // The raw line was cut when it was held, so there is nothing to score: it stays held and
        // flagged, for a later sheet or manual entry.
        UUID alert =
            alerts.ensureAlert(
                datasetId,
                IngestAlert.Kind.INVALID_ROW,
                row.providerPlayerId(),
                row.matchId(),
                ROW_TOO_LARGE,
                now);
        alerts.holdRow(
            datasetId,
            row.matchId(),
            row.providerPlayerId(),
            row.raw(),
            ROW_TOO_LARGE,
            null,
            alert,
            now);
        continue;
      }
      StatLineDto line = json.read(row.raw(), StatLineDto.class);
      var verdict = ProviderLineValidator.check(schema, line);
      if (!verdict.valid()) {
        hold(
            datasetId,
            row.matchId(),
            line,
            IngestAlert.Kind.INVALID_ROW,
            verdict.reason(),
            verdict.field(),
            now);
        continue;
      }
      List<ProviderValue> stored = stats.providerValues(datasetId, row.matchId());
      Map<UUID, ProviderStatLineDto> lines = linesOf(stored);
      if (lines.containsKey(seasonPlayerId)) {
        hold(
            datasetId,
            row.matchId(),
            line,
            IngestAlert.Kind.INVALID_ROW,
            DUPLICATE_PLAYER,
            null,
            now);
        continue;
      }
      lines.put(seasonPlayerId, verdict.toLine(seasonPlayerId));
      List<ProviderStatLineDto> all = List.copyOf(lines.values());
      if (!sameValues(stored, MatchStatsService.providerValues(all))) {
        matchStats.putProviderStats(datasetId, row.matchId(), all);
        changed++;
      }
      alerts.deleteHeld(datasetId, row.matchId(), providerPlayerId);
      // The unmapped alert is the admin's to close (AlertService.map); only invalid-row ones here.
      alerts.resolveSettled(List.of(row.alertId()), true, now);
    }
    return changed;
  }

  private void hold(
      UUID datasetId,
      String matchId,
      StatLineDto line,
      IngestAlert.Kind kind,
      String reason,
      String field,
      Instant now) {
    String provider = key(line.playerId());
    String capField = field == null ? null : cap(field, TEXT_MAX);
    String why = capField == null ? reason : reason + " (" + capField + ")";
    UUID alert = alerts.ensureAlert(datasetId, kind, provider, matchId, why, now);
    String raw = json.write(line);
    if (storedBytes(raw) > RAW_MAX_BYTES) {
      raw = json.write(Map.of("truncated", true));
    }
    alerts.holdRow(datasetId, matchId, provider, raw, reason, capField, alert, now);
  }

  /**
   * The size of compact JSON once jsonb prints it: its UTF-8 bytes plus the one space jsonb adds
   * after each comma and colon (counted for all of them, so never an underestimate).
   */
  static int storedBytes(String compactJson) {
    int bytes = compactJson.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
    for (int i = 0; i < compactJson.length(); i++) {
      char c = compactJson.charAt(i);
      if (c == ',' || c == ':') {
        bytes++;
      }
    }
    return bytes;
  }

  /**
   * The key a provider player id is held, alerted and mapped under: the id itself when it fits the
   * 128-char storage cap, otherwise its first chars plus a hash of the whole id, so longer ids that
   * share a prefix stay apart and every lookup derives the same key.
   */
  static String key(String providerPlayerId) {
    if (providerPlayerId.length() <= PLAYER_ID_MAX) {
      return providerPlayerId;
    }
    try {
      byte[] digest =
          java.security.MessageDigest.getInstance("SHA-256")
              .digest(providerPlayerId.getBytes(java.nio.charset.StandardCharsets.UTF_8));
      String hash = java.util.HexFormat.of().formatHex(digest, 0, 8);
      int cut = PLAYER_ID_MAX - 1 - hash.length();
      if (Character.isHighSurrogate(providerPlayerId.charAt(cut - 1))) {
        cut--; // never split a surrogate pair
      }
      return providerPlayerId.substring(0, cut) + "~" + hash;
    } catch (java.security.NoSuchAlgorithmException e) {
      throw new IllegalStateException(e);
    }
  }

  private static String cap(String text, int max) {
    return text.length() <= max ? text : text.substring(0, max);
  }

  private boolean isTruncated(String raw) {
    Map<String, Object> parsed =
        json.read(raw, new com.fasterxml.jackson.core.type.TypeReference<Map<String, Object>>() {});
    return Boolean.TRUE.equals(parsed.get("truncated"));
  }

  private List<StatDto> schemaOf(UUID datasetId) {
    String packId = seasons.packId(datasetId).orElseThrow();
    return packs.get(packId).statSchema();
  }

  /** Groups stored values back into one line per dataset player. */
  static Map<UUID, ProviderStatLineDto> linesOf(List<ProviderValue> values) {
    Map<UUID, Map<String, BigDecimal>> stats = new LinkedHashMap<>();
    Map<UUID, Map<String, Map<String, BigDecimal>>> events = new LinkedHashMap<>();
    for (ProviderValue v : values) {
      stats.computeIfAbsent(v.seasonPlayerId(), k -> new HashMap<>());
      events.computeIfAbsent(v.seasonPlayerId(), k -> new HashMap<>());
      if (EffectiveStats.NO_EVENT.equals(v.eventType())) {
        stats.get(v.seasonPlayerId()).put(v.stat(), v.value());
      } else {
        events
            .get(v.seasonPlayerId())
            .computeIfAbsent(v.stat(), k -> new HashMap<>())
            .put(v.eventType(), v.value());
      }
    }
    Map<UUID, ProviderStatLineDto> lines = new LinkedHashMap<>();
    stats.forEach(
        (player, s) -> lines.put(player, new ProviderStatLineDto(player, s, events.get(player))));
    return lines;
  }

  /** Same values, whatever their order or scale. */
  static boolean sameValues(List<ProviderValue> a, List<ProviderValue> b) {
    Map<List<Object>, BigDecimal> left = keyed(a);
    Map<List<Object>, BigDecimal> right = keyed(b);
    if (!left.keySet().equals(right.keySet())) {
      return false;
    }
    return left.entrySet().stream()
        .allMatch(e -> e.getValue().compareTo(right.get(e.getKey())) == 0);
  }

  private static Map<List<Object>, BigDecimal> keyed(List<ProviderValue> values) {
    return values.stream()
        .collect(
            Collectors.toMap(
                v -> List.<Object>of(v.seasonPlayerId(), v.stat(), v.eventType()),
                ProviderValue::value,
                (x, y) -> y));
  }
}
