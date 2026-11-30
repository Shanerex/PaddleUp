package com.paddleup.scoring.repository;

import com.paddleup.packs.dto.StatSheetDto;
import com.paddleup.scoring.model.FetchedSheet;
import com.paddleup.scoring.util.Sql;
import com.paddleup.scoring.util.StoredJson;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** The last sheet fetched per (adapter key, external match id): a cache, overwritten each fetch. */
@Repository
public class IngestFetchRepository {

  private final JdbcClient jdbc;
  private final StoredJson json;

  public IngestFetchRepository(JdbcClient jdbc, com.fasterxml.jackson.databind.ObjectMapper app) {
    this.jdbc = jdbc;
    this.json = new StoredJson(app);
  }

  public Optional<FetchedSheet> find(String adapterKey, String externalMatchId) {
    return jdbc.sql(
            "SELECT sheet::text AS sheet, fetched_at FROM ingest_fetches"
                + " WHERE adapter_key = ? AND external_match_id = ?")
        .params(adapterKey, externalMatchId)
        .query(
            (rs, n) ->
                new FetchedSheet(
                    json.read(rs.getString("sheet"), StatSheetDto.class),
                    Sql.instant(rs, "fetched_at")))
        .optional();
  }

  public void upsert(
      String adapterKey, String externalMatchId, StatSheetDto sheet, Instant now, UUID runId) {
    jdbc.sql(
            """
            INSERT INTO ingest_fetches (adapter_key, external_match_id, sheet, completed,
                                        completed_at, fetched_at, run_id)
            VALUES (?, ?, ?::jsonb, ?, ?, ?, ?)
            ON CONFLICT (adapter_key, external_match_id) DO UPDATE
            SET sheet = EXCLUDED.sheet, completed = EXCLUDED.completed,
                completed_at = EXCLUDED.completed_at, fetched_at = EXCLUDED.fetched_at,
                run_id = EXCLUDED.run_id
            """)
        .params(
            adapterKey,
            externalMatchId,
            json.write(sheet),
            sheet.completed(),
            Sql.utc(sheet.completedAt()),
            Sql.utc(now),
            runId)
        .update();
  }
}
