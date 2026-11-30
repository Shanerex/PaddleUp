package com.paddleup.scoring.repository;

import com.paddleup.scoring.model.IngestRun;
import com.paddleup.scoring.model.IngestRunMatch;
import com.paddleup.scoring.util.Sql;
import java.sql.Array;
import java.sql.SQLException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Ingestion run records and the budget figures derived from them. Rows are never deleted. */
@Repository
public class IngestRunRepository {

  private static final String COLUMNS =
      """
      r.id, r.dataset_id, r.trigger_kind, r.actor, r.room_id, r.started_at, r.ended_at, r.outcome,
      r.refusal, r.provider_calls, r.reused_fetches, r.applied_count, r.unchanged_count,
      r.not_completed_count, r.failed_count, r.not_fetched_count, r.refused_count, r.held_count,
      r.not_fetched
      """;

  private static final RowMapper<IngestRun> MAPPER =
      (rs, n) -> {
        Array notFetched = rs.getArray("not_fetched");
        return new IngestRun(
            rs.getObject("id", UUID.class),
            rs.getObject("dataset_id", UUID.class),
            IngestRun.Trigger.of(rs.getString("trigger_kind")),
            rs.getObject("actor", UUID.class),
            rs.getObject("room_id", UUID.class),
            Sql.instant(rs, "started_at"),
            Sql.instant(rs, "ended_at"),
            IngestRun.Outcome.of(rs.getString("outcome")),
            rs.getString("refusal"),
            rs.getInt("provider_calls"),
            rs.getInt("reused_fetches"),
            new IngestRun.Counts(
                rs.getInt("applied_count"),
                rs.getInt("unchanged_count"),
                rs.getInt("not_completed_count"),
                rs.getInt("failed_count"),
                rs.getInt("not_fetched_count"),
                rs.getInt("refused_count"),
                rs.getInt("held_count")),
            strings(notFetched));
      };

  private final JdbcClient jdbc;

  public IngestRunRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  private static List<String> strings(Array array) throws SQLException {
    return array == null ? List.of() : Arrays.asList((String[]) array.getArray());
  }

  /**
   * Inserts a running row. Returns false when the dataset already has a running run (the partial
   * unique index), leaving nothing written.
   */
  public boolean insertRunning(
      UUID id, UUID datasetId, IngestRun.Trigger trigger, UUID actor, UUID roomId, Instant now) {
    // ON CONFLICT leaves the transaction usable, which a caught unique violation would not.
    return jdbc.sql(
                "INSERT INTO ingest_runs (id, dataset_id, trigger_kind, actor, room_id, started_at,"
                    + " outcome) VALUES (?, ?, ?, ?, ?, ?, 'running') ON CONFLICT DO NOTHING")
            .params(id, datasetId, trigger.db(), actor, roomId, Sql.utc(now))
            .update()
        == 1;
  }

  /** Inserts a record of a trigger that was refused, already ended. */
  public void insertRefused(
      UUID id,
      UUID datasetId,
      IngestRun.Trigger trigger,
      UUID actor,
      UUID roomId,
      Instant now,
      String refusal,
      int refusedMatches) {
    jdbc.sql(
            "INSERT INTO ingest_runs (id, dataset_id, trigger_kind, actor, room_id, started_at,"
                + " ended_at, outcome, refusal, refused_count)"
                + " VALUES (?, ?, ?, ?, ?, ?, ?, 'refused', ?, ?)")
        .params(
            id,
            datasetId,
            trigger.db(),
            actor,
            roomId,
            Sql.utc(now),
            Sql.utc(now),
            refusal,
            refusedMatches)
        .update();
  }

  public Optional<UUID> activeRun(UUID datasetId) {
    return jdbc.sql("SELECT id FROM ingest_runs WHERE dataset_id = ? AND outcome = 'running'")
        .param(datasetId)
        .query(UUID.class)
        .optional();
  }

  public Optional<IngestRun> find(UUID id) {
    return jdbc.sql("SELECT " + COLUMNS + " FROM ingest_runs r WHERE r.id = ?")
        .param(id)
        .query(MAPPER)
        .optional();
  }

  /** The newest runs first. */
  public List<IngestRun> list(int limit) {
    return jdbc.sql("SELECT " + COLUMNS + " FROM ingest_runs r ORDER BY r.started_at DESC LIMIT ?")
        .param(limit)
        .query(MAPPER)
        .list();
  }

  /** Counts one provider call for the run and stamps it with the time it was made. */
  public void addProviderCall(UUID runId, Instant now) {
    jdbc.sql("UPDATE ingest_runs SET provider_calls = provider_calls + 1 WHERE id = ?")
        .param(runId)
        .update();
    jdbc.sql("INSERT INTO ingest_calls (run_id, made_at) VALUES (?, ?)")
        .params(runId, Sql.utc(now))
        .update();
  }

  public void addReusedFetch(UUID runId) {
    jdbc.sql("UPDATE ingest_runs SET reused_fetches = reused_fetches + 1 WHERE id = ?")
        .param(runId)
        .update();
  }

  public void insertMatch(UUID runId, IngestRunMatch match) {
    jdbc.sql(
            "INSERT INTO ingest_run_matches (run_id, match_id, result, held_rows, reused)"
                + " VALUES (?, ?, ?, ?, ?)")
        .params(runId, match.matchId(), match.result().db(), match.held(), match.reused())
        .update();
  }

  public List<IngestRunMatch> matches(UUID runId) {
    return jdbc.sql(
            "SELECT match_id, result, held_rows, reused FROM ingest_run_matches"
                + " WHERE run_id = ? ORDER BY match_id")
        .param(runId)
        .query(
            (rs, n) ->
                new IngestRunMatch(
                    rs.getString("match_id"),
                    IngestRunMatch.Result.of(rs.getString("result")),
                    rs.getInt("held_rows"),
                    rs.getBoolean("reused")))
        .list();
  }

  /**
   * Ends the run: the outcome and end time, and the counts taken from the run's match rows, so they
   * always add up to the matches seen.
   */
  public void finish(
      UUID runId, IngestRun.Outcome outcome, Instant now, List<String> notFetched, String refusal) {
    jdbc.sql(
            """
            UPDATE ingest_runs r SET outcome = ?, ended_at = ?, not_fetched = ?::text[], refusal = ?,
              applied_count = (SELECT count(*) FROM ingest_run_matches m
                               WHERE m.run_id = r.id AND m.result = 'applied'),
              unchanged_count = (SELECT count(*) FROM ingest_run_matches m
                                 WHERE m.run_id = r.id AND m.result = 'unchanged'),
              not_completed_count = (SELECT count(*) FROM ingest_run_matches m
                                     WHERE m.run_id = r.id AND m.result = 'not_completed'),
              failed_count = (SELECT count(*) FROM ingest_run_matches m
                              WHERE m.run_id = r.id AND m.result = 'failed'),
              not_fetched_count = (SELECT count(*) FROM ingest_run_matches m
                                   WHERE m.run_id = r.id AND m.result = 'not_fetched'),
              refused_count = (SELECT count(*) FROM ingest_run_matches m
                               WHERE m.run_id = r.id AND m.result = 'refused'),
              held_count = (SELECT COALESCE(sum(m.held_rows), 0) FROM ingest_run_matches m
                            WHERE m.run_id = r.id)
            WHERE r.id = ? AND r.outcome = 'running'
            """)
        .params(
            outcome.db(),
            Sql.utc(now),
            "{"
                + String.join(",", notFetched.stream().map(IngestRunRepository::quote).toList())
                + "}",
            refusal,
            runId)
        .update();
  }

  private static String quote(String text) {
    return "\"" + text.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
  }

  /**
   * Marks every running run interrupted (after a restart) with its counts taken from the match rows
   * it had written; returns how many.
   */
  public int interruptRunning(Instant now) {
    List<UUID> ids =
        jdbc.sql("SELECT id FROM ingest_runs WHERE outcome = 'running'").query(UUID.class).list();
    for (UUID id : ids) {
      finish(id, IngestRun.Outcome.INTERRUPTED, now, List.of(), null);
    }
    return ids.size();
  }

  /** Takes the one lock every budget check and spend goes through, held to the transaction end. */
  public void lockBudget() {
    jdbc.sql("SELECT pg_advisory_xact_lock(hashtext('ingest-budget'))").query().singleRow();
  }

  /** Provider calls made in [from, to), whichever day their run started. */
  public int callsBetween(Instant from, Instant to) {
    return jdbc.sql("SELECT count(*) FROM ingest_calls WHERE made_at >= ? AND made_at < ?")
        .params(Sql.utc(from), Sql.utc(to))
        .query(Integer.class)
        .single();
  }

  /** Provider calls made in [from, to) by runs that were not the nightly job. */
  public int onDemandCallsBetween(Instant from, Instant to) {
    return jdbc.sql(
            "SELECT count(*) FROM ingest_calls c JOIN ingest_runs r ON r.id = c.run_id"
                + " WHERE r.trigger_kind <> 'nightly' AND c.made_at >= ? AND c.made_at < ?")
        .params(Sql.utc(from), Sql.utc(to))
        .query(Integer.class)
        .single();
  }

  /** Provider calls made for one room's runs in [from, to). */
  public int roomCallsBetween(UUID roomId, Instant from, Instant to) {
    return jdbc.sql(
            "SELECT count(*) FROM ingest_calls c JOIN ingest_runs r ON r.id = c.run_id"
                + " WHERE r.room_id = ? AND c.made_at >= ? AND c.made_at < ?")
        .params(roomId, Sql.utc(from), Sql.utc(to))
        .query(Integer.class)
        .single();
  }

  /** The start of the room's latest run other than {@code except} that was not refused. */
  public Optional<Instant> lastRoomRunStart(UUID roomId, UUID except) {
    return jdbc.sql(
            "SELECT max(started_at) AS last FROM ingest_runs"
                + " WHERE room_id = ? AND outcome <> 'refused' AND id <> ?")
        .params(roomId, except)
        .query((rs, n) -> Sql.instant(rs, "last"))
        .optional()
        .filter(java.util.Objects::nonNull);
  }
}
