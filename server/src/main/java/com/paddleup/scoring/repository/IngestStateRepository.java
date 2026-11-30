package com.paddleup.scoring.repository;

import com.paddleup.scoring.model.MatchState;
import com.paddleup.scoring.util.Sql;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Where each dataset match stands for ingestion, and which matches a run should look at. */
@Repository
public class IngestStateRepository {

  private final JdbcClient jdbc;

  public IngestStateRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  public Optional<MatchState> find(UUID datasetId, String matchId) {
    return jdbc.sql(
            "SELECT match_id, status, completed_at, last_run_id, attempts FROM ingest_match_state"
                + " WHERE dataset_id = ? AND match_id = ?")
        .params(datasetId, matchId)
        .query(
            (rs, n) ->
                new MatchState(
                    rs.getString("match_id"),
                    MatchState.Status.of(rs.getString("status")),
                    Sql.instant(rs, "completed_at"),
                    rs.getObject("last_run_id", UUID.class),
                    rs.getInt("attempts")))
        .optional();
  }

  /**
   * Records the match's state after a run. {@code attempts} counts only nightly looks since the
   * match last applied ({@code nightlyLook}); an on-demand look never uses one up, so a match
   * checked by hand while it is live still gets its nightly fetches.
   */
  public void upsert(
      UUID datasetId,
      String matchId,
      MatchState.Status status,
      Instant completedAt,
      UUID runId,
      boolean nightlyLook) {
    jdbc.sql(
            """
            INSERT INTO ingest_match_state (dataset_id, match_id, status, completed_at,
                                            last_run_id, attempts)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT (dataset_id, match_id) DO UPDATE
            SET status = EXCLUDED.status,
                completed_at = COALESCE(EXCLUDED.completed_at, ingest_match_state.completed_at),
                last_run_id = EXCLUDED.last_run_id,
                attempts = CASE WHEN EXCLUDED.status = 'applied' THEN 0
                                ELSE ingest_match_state.attempts + ? END
            """)
        .params(
            datasetId,
            matchId,
            status.db(),
            Sql.utc(completedAt),
            runId,
            nightlyLook && status != MatchState.Status.APPLIED ? 1 : 0,
            nightlyLook && status != MatchState.Status.APPLIED ? 1 : 0)
        .update();
  }

  /**
   * Matches a run looks at: started, and either never looked at, not completed or failed with fewer
   * than {@code maxAttempts} looks since it last applied, or applied with a completion time within
   * {@code since}. Matches never looked at come first, then play order, so a match that keeps
   * failing never starves a new one at the run's call cap. Reads only the dataset's own matches.
   */
  public List<String> dueNightly(UUID datasetId, Instant now, Instant since, int maxAttempts) {
    return jdbc.sql(
            """
            SELECT m.match_id FROM scoring_matches m
            LEFT JOIN ingest_match_state s
              ON s.dataset_id = m.dataset_id AND s.match_id = m.match_id
            WHERE m.dataset_id = ? AND m.starts_at <= ?
              AND (s.status IS NULL
                   OR (s.status IN ('not_completed', 'failed') AND s.attempts < ?)
                   OR (s.status = 'applied'
                       AND (s.completed_at IS NULL OR s.completed_at >= ?)))
            ORDER BY (s.status IS NOT NULL), m.starts_at, m.match_id
            """)
        .params(datasetId, Sql.utc(now), maxAttempts, Sql.utc(since))
        .query(String.class)
        .list();
  }

  /** Takes the match's write lock, held to the transaction end. */
  public void lockMatch(UUID datasetId, String matchId) {
    jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(?))")
        .param("ingest-match:" + datasetId + ":" + matchId)
        .query()
        .singleRow();
  }

  /** Datasets that have at least one match. */
  public List<UUID> datasetsWithMatches() {
    return jdbc.sql("SELECT DISTINCT dataset_id FROM scoring_matches ORDER BY dataset_id")
        .query(UUID.class)
        .list();
  }

  /** True when the match is one of the dataset's. */
  public boolean matchExists(UUID datasetId, String matchId) {
    return jdbc.sql(
            "SELECT EXISTS (SELECT 1 FROM scoring_matches WHERE dataset_id = ? AND match_id = ?)")
        .params(datasetId, matchId)
        .query(Boolean.class)
        .single();
  }
}
