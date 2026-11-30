package com.paddleup.scoring.repository;

import com.paddleup.scoring.model.HeldRow;
import com.paddleup.scoring.model.IngestAlert;
import com.paddleup.scoring.util.Sql;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Admin alerts, the rows held raw behind them, and the admin's player maps. */
@Repository
public class IngestAlertRepository {

  private static final RowMapper<IngestAlert> ALERT =
      (rs, n) ->
          new IngestAlert(
              rs.getObject("id", UUID.class),
              rs.getObject("dataset_id", UUID.class),
              IngestAlert.Kind.of(rs.getString("kind")),
              rs.getString("provider_player_id"),
              rs.getString("match_id"),
              rs.getString("reason"),
              IngestAlert.Status.of(rs.getString("status")),
              Sql.instant(rs, "created_at"),
              rs.getObject("resolved_by", UUID.class),
              Sql.instant(rs, "resolved_at"));

  private static final String ALERT_COLUMNS =
      "id, dataset_id, kind, provider_player_id, match_id, reason, status, created_at,"
          + " resolved_by, resolved_at";

  private final JdbcClient jdbc;

  public IngestAlertRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  // ---- player maps ----

  /** The season player an admin mapped this provider player to, if any. */
  public Optional<UUID> mappedPlayer(UUID datasetId, String providerPlayerId) {
    return jdbc.sql(
            "SELECT season_player_id FROM ingest_player_maps"
                + " WHERE dataset_id = ? AND provider_player_id = ?")
        .params(datasetId, providerPlayerId)
        .query(UUID.class)
        .optional();
  }

  /** Every admin map of the dataset, provider player id to season player id. */
  public java.util.Map<String, UUID> maps(UUID datasetId) {
    var out = new java.util.HashMap<String, UUID>();
    jdbc.sql(
            "SELECT provider_player_id, season_player_id FROM ingest_player_maps"
                + " WHERE dataset_id = ?")
        .param(datasetId)
        .query(
            (rs, n) -> {
              out.put(
                  rs.getString("provider_player_id"), rs.getObject("season_player_id", UUID.class));
              return null;
            })
        .list();
    return out;
  }

  public void upsertMap(
      UUID datasetId, String providerPlayerId, UUID seasonPlayerId, UUID admin, Instant now) {
    jdbc.sql(
            """
            INSERT INTO ingest_player_maps (dataset_id, provider_player_id, season_player_id,
                                            mapped_by, mapped_at)
            VALUES (?, ?, ?, ?, ?)
            ON CONFLICT (dataset_id, provider_player_id) DO UPDATE
            SET season_player_id = EXCLUDED.season_player_id, mapped_by = EXCLUDED.mapped_by,
                mapped_at = EXCLUDED.mapped_at
            """)
        .params(datasetId, providerPlayerId, seasonPlayerId, admin, Sql.utc(now))
        .update();
  }

  // ---- alerts ----

  /**
   * Creates the alert unless one already stands for the same key (unique indexes: one unmapped
   * alert ever per player; one invalid-row alert per player and match). Returns the alert's id
   * either way.
   */
  public UUID ensureAlert(
      UUID datasetId,
      IngestAlert.Kind kind,
      String providerPlayerId,
      String matchId,
      String reason,
      Instant now) {
    jdbc.sql(
            """
            INSERT INTO ingest_alerts (id, dataset_id, kind, provider_player_id, match_id, reason,
                                       created_at)
            VALUES (?, ?, ?, ?, ?, ?, ?)
            ON CONFLICT DO NOTHING
            """)
        .params(
            UUID.randomUUID(),
            datasetId,
            kind.db(),
            providerPlayerId,
            matchId,
            reason,
            Sql.utc(now))
        .update();
    if (kind == IngestAlert.Kind.INVALID_ROW) {
      // An alert the system settled (provider fixed the row; no admin resolved it) opens again when
      // the same row goes bad again. One an admin resolved stays resolved.
      jdbc.sql(
              """
              UPDATE ingest_alerts SET status = 'open', resolved_at = NULL, reason = ?
              WHERE dataset_id = ? AND kind = 'invalid_row' AND provider_player_id = ?
                AND match_id = ? AND status <> 'open' AND resolved_by IS NULL
              """)
          .params(reason, datasetId, providerPlayerId, matchId)
          .update();
    }
    String keyed =
        kind == IngestAlert.Kind.UNMAPPED
            ? "dataset_id = ? AND kind = 'unmapped' AND provider_player_id = ?"
            : "dataset_id = ? AND kind = 'invalid_row' AND provider_player_id = ? AND match_id = ?";
    var sql = jdbc.sql("SELECT id FROM ingest_alerts WHERE " + keyed);
    return (kind == IngestAlert.Kind.UNMAPPED
            ? sql.params(datasetId, providerPlayerId)
            : sql.params(datasetId, providerPlayerId, matchId))
        .query(UUID.class)
        .single();
  }

  public Optional<IngestAlert> find(UUID id) {
    return jdbc.sql("SELECT " + ALERT_COLUMNS + " FROM ingest_alerts WHERE id = ?")
        .param(id)
        .query(ALERT)
        .optional();
  }

  /**
   * The alert, its row locked to the end of the transaction: a second admin action on the same
   * alert waits here, then sees the status the first left.
   */
  public Optional<IngestAlert> findForUpdate(UUID id) {
    return jdbc.sql("SELECT " + ALERT_COLUMNS + " FROM ingest_alerts WHERE id = ? FOR UPDATE")
        .param(id)
        .query(ALERT)
        .optional();
  }

  /** Alerts by status (all when null), oldest first. */
  public List<IngestAlert> list(IngestAlert.Status status, int limit) {
    return status == null
        ? jdbc.sql(
                "SELECT " + ALERT_COLUMNS + " FROM ingest_alerts ORDER BY created_at, id LIMIT ?")
            .param(limit)
            .query(ALERT)
            .list()
        : jdbc.sql(
                "SELECT "
                    + ALERT_COLUMNS
                    + " FROM ingest_alerts WHERE status = ? ORDER BY created_at, id LIMIT ?")
            .params(status.db(), limit)
            .query(ALERT)
            .list();
  }

  /** Resolves an open alert; false when it is not open any more. */
  public boolean resolve(UUID id, IngestAlert.Status status, UUID admin, Instant now) {
    return jdbc.sql(
                "UPDATE ingest_alerts SET status = ?, resolved_by = ?, resolved_at = ?"
                    + " WHERE id = ? AND status = 'open'")
            .params(status.db(), admin, Sql.utc(now), id)
            .update()
        == 1;
  }

  // ---- held rows ----

  /** Keeps the row raw and unscored; an unchanged row is not rewritten. */
  public void holdRow(
      UUID datasetId,
      String matchId,
      String providerPlayerId,
      String raw,
      String reason,
      String field,
      UUID alertId,
      Instant now) {
    jdbc.sql(
            """
            INSERT INTO ingest_held_rows (dataset_id, match_id, provider_player_id, raw, reason,
                                          field, alert_id, held_at)
            VALUES (?, ?, ?, ?::jsonb, ?, ?, ?, ?)
            ON CONFLICT (dataset_id, match_id, provider_player_id) DO UPDATE
            SET raw = EXCLUDED.raw, reason = EXCLUDED.reason, field = EXCLUDED.field,
                alert_id = EXCLUDED.alert_id
            WHERE ingest_held_rows.raw IS DISTINCT FROM EXCLUDED.raw
               OR ingest_held_rows.reason IS DISTINCT FROM EXCLUDED.reason
               OR ingest_held_rows.field IS DISTINCT FROM EXCLUDED.field
               OR ingest_held_rows.alert_id IS DISTINCT FROM EXCLUDED.alert_id
            """)
        .params(datasetId, matchId, providerPlayerId, raw, reason, field, alertId, Sql.utc(now))
        .update();
  }

  public List<HeldRow> heldRows(UUID datasetId, String matchId) {
    return jdbc.sql(
            "SELECT match_id, provider_player_id, raw::text AS raw, reason, field, alert_id"
                + " FROM ingest_held_rows WHERE dataset_id = ? AND match_id = ?"
                + " ORDER BY provider_player_id")
        .params(datasetId, matchId)
        .query(HELD)
        .list();
  }

  /** Every match's held row for one provider player, in match order. */
  public List<HeldRow> heldRowsOfPlayer(UUID datasetId, String providerPlayerId) {
    return jdbc.sql(
            "SELECT match_id, provider_player_id, raw::text AS raw, reason, field, alert_id"
                + " FROM ingest_held_rows WHERE dataset_id = ? AND provider_player_id = ?"
                + " ORDER BY match_id")
        .params(datasetId, providerPlayerId)
        .query(HELD)
        .list();
  }

  /**
   * Drops the match's held rows of exactly these players (they resolved in a later sheet) and
   * returns the alerts those rows pointed to.
   */
  public Set<UUID> deleteHeldOf(UUID datasetId, String matchId, Set<String> resolved) {
    if (resolved.isEmpty()) {
      return Set.of();
    }
    return new java.util.HashSet<>(
        jdbc.sql(
                "DELETE FROM ingest_held_rows WHERE dataset_id = ? AND match_id = ?"
                    + " AND provider_player_id = ANY (?::text[]) RETURNING alert_id")
            .params(
                datasetId,
                matchId,
                "{"
                    + String.join(",", resolved.stream().map(IngestAlertRepository::quote).toList())
                    + "}")
            .query(UUID.class)
            .list());
  }

  /**
   * Closes, as the system and not an admin, each open alert among these that no held row points to
   * any more: an unmapped one becomes mapped (the player is scored now), an invalid-row one
   * dismissed (the provider fixed the row). With {@code invalidOnly}, unmapped alerts are left to
   * the admin. An alert another transaction holds locked is skipped, never waited for.
   */
  public void resolveSettled(
      java.util.Collection<UUID> alertIds, boolean invalidOnly, Instant now) {
    if (alertIds.isEmpty()) {
      return;
    }
    String ids =
        "{" + String.join(",", alertIds.stream().distinct().map(UUID::toString).toList()) + "}";
    jdbc.sql(
            """
            UPDATE ingest_alerts SET
              status = CASE kind WHEN 'unmapped' THEN 'mapped' ELSE 'dismissed' END,
              resolved_at = ?
            WHERE id IN (
              SELECT a.id FROM ingest_alerts a
              WHERE a.id = ANY (?::uuid[]) AND a.status = 'open'
                AND (? = false OR a.kind = 'invalid_row')
                AND NOT EXISTS (SELECT 1 FROM ingest_held_rows h WHERE h.alert_id = a.id)
              FOR UPDATE SKIP LOCKED)
            """)
        .params(Sql.utc(now), ids, invalidOnly)
        .update();
  }

  public void deleteHeld(UUID datasetId, String matchId, String providerPlayerId) {
    jdbc.sql(
            "DELETE FROM ingest_held_rows WHERE dataset_id = ? AND match_id = ?"
                + " AND provider_player_id = ?")
        .params(datasetId, matchId, providerPlayerId)
        .update();
  }

  private static String quote(String text) {
    return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }

  private static final RowMapper<HeldRow> HELD =
      (rs, n) ->
          new HeldRow(
              rs.getString("match_id"),
              rs.getString("provider_player_id"),
              rs.getString("raw"),
              rs.getString("reason"),
              rs.getString("field"),
              rs.getObject("alert_id", UUID.class));
}
