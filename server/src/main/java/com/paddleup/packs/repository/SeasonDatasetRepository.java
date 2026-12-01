package com.paddleup.packs.repository;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.paddleup.packs.dto.CareerRecordDto;
import com.paddleup.packs.dto.DatasetFacetsDto;
import com.paddleup.packs.dto.DatasetSummaryDto;
import com.paddleup.packs.dto.SeasonDatasetDto;
import com.paddleup.packs.dto.SeasonPlayerDto;
import com.paddleup.packs.util.Sql;
import java.sql.Array;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.BatchPreparedStatementSetter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Season dataset rows. Both tables are append-only: this class inserts and selects only. */
@Repository
public class SeasonDatasetRepository {

  private static final String SUMMARY_COLUMNS =
      "id, version, pack_version, source_format, imported_at, player_count, rejected_count";

  private static final RowMapper<DatasetSummaryDto> SUMMARY =
      (rs, n) ->
          new DatasetSummaryDto(
              rs.getObject("id", UUID.class),
              rs.getInt("version"),
              rs.getString("pack_version"),
              rs.getString("source_format"),
              Sql.instant(rs, "imported_at"),
              rs.getInt("player_count"),
              rs.getInt("rejected_count"));

  private static final TypeReference<Map<String, CareerRecordDto>> CAREER =
      new TypeReference<>() {};

  private final RowMapper<SeasonPlayerDto> player =
      (rs, n) ->
          new SeasonPlayerDto(
              rs.getObject("id", UUID.class),
              rs.getInt("position"),
              rs.getString("name"),
              rs.getString("country"),
              rs.getString("role_key"),
              strings(rs.getArray("tag_keys")),
              rs.getLong("base_price"),
              rs.getString("set_name"),
              rs.getString("provider_player_id"),
              career(rs.getString("career_stats")));

  private final JdbcClient jdbc;
  private final JdbcTemplate template;
  private final ObjectMapper json;

  public SeasonDatasetRepository(JdbcClient jdbc, JdbcTemplate template, ObjectMapper json) {
    this.jdbc = jdbc;
    this.template = template;
    this.json = json;
  }

  private Map<String, CareerRecordDto> career(String text) {
    if (text == null) {
      return Map.of();
    }
    try {
      return json.readValue(text, CAREER);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Unreadable career_stats", e);
    }
  }

  private String careerJson(Map<String, CareerRecordDto> career) {
    if (career.isEmpty()) {
      return null;
    }
    try {
      return json.writeValueAsString(career);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("Unwritable career_stats", e);
    }
  }

  private static List<String> strings(Array array) throws SQLException {
    return Arrays.asList((String[]) array.getArray());
  }

  /**
   * The next version for the pack. Holds a transaction-scoped lock on the pack id so two imports
   * cannot pick the same number; the unique constraint is the backstop.
   */
  public int nextVersion(String packId) {
    jdbc.sql("SELECT pg_advisory_xact_lock(hashtext(?))")
        .param("season_datasets:" + packId)
        .query()
        .singleRow();
    return jdbc.sql("SELECT COALESCE(MAX(version), 0) + 1 FROM season_datasets WHERE pack_id = ?")
        .param(packId)
        .query(Integer.class)
        .single();
  }

  public void insert(
      UUID id,
      String packId,
      int version,
      String packVersion,
      String sourceFormat,
      UUID importedBy,
      Instant importedAt,
      int rejectedCount,
      List<String> setOrder,
      List<SeasonPlayerDto> players) {
    template.update(
        con -> {
          PreparedStatement ps =
              con.prepareStatement(
                  "INSERT INTO season_datasets (id, pack_id, version, pack_version, source_format,"
                      + " imported_by, imported_at, player_count, rejected_count, set_order)"
                      + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)");
          ps.setObject(1, id);
          ps.setString(2, packId);
          ps.setInt(3, version);
          ps.setString(4, packVersion);
          ps.setString(5, sourceFormat);
          ps.setObject(6, importedBy);
          ps.setObject(7, Sql.utc(importedAt));
          ps.setInt(8, players.size());
          ps.setInt(9, rejectedCount);
          ps.setArray(10, con.createArrayOf("text", setOrder.toArray()));
          return ps;
        });
    template.batchUpdate(
        "INSERT INTO season_players (id, dataset_id, position, name, country, role_key, tag_keys,"
            + " base_price, set_name, provider_player_id, career_stats)"
            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
        new BatchPreparedStatementSetter() {
          @Override
          public void setValues(PreparedStatement ps, int i) throws SQLException {
            SeasonPlayerDto p = players.get(i);
            ps.setObject(1, p.id());
            ps.setObject(2, id);
            ps.setInt(3, p.position());
            ps.setString(4, p.name());
            ps.setString(5, p.country());
            ps.setString(6, p.role());
            ps.setArray(7, ps.getConnection().createArrayOf("text", p.tags().toArray()));
            ps.setLong(8, p.basePrice());
            ps.setString(9, p.set());
            ps.setString(10, p.providerId());
            ps.setObject(11, careerJson(p.career()), Types.OTHER);
          }

          @Override
          public int getBatchSize() {
            return players.size();
          }
        });
  }

  /**
   * The newest version's distinct roles, tags and base prices, read by the database so the players
   * themselves are never loaded.
   */
  public Optional<DatasetFacetsDto> latestFacets(String packId) {
    return latestSummary(packId)
        .map(
            d ->
                new DatasetFacetsDto(
                    d.version(),
                    Set.copyOf(
                        jdbc.sql(
                                "SELECT DISTINCT role_key FROM season_players WHERE dataset_id = ?")
                            .param(d.id())
                            .query(String.class)
                            .list()),
                    Set.copyOf(
                        jdbc.sql(
                                "SELECT DISTINCT unnest(tag_keys) FROM season_players"
                                    + " WHERE dataset_id = ?")
                            .param(d.id())
                            .query(String.class)
                            .list()),
                    Set.copyOf(
                        jdbc.sql(
                                "SELECT DISTINCT base_price FROM season_players"
                                    + " WHERE dataset_id = ?")
                            .param(d.id())
                            .query(Long.class)
                            .list())));
  }

  public Optional<DatasetSummaryDto> latestSummary(String packId) {
    return jdbc.sql(
            "SELECT "
                + SUMMARY_COLUMNS
                + " FROM season_datasets WHERE pack_id = ? ORDER BY version DESC LIMIT 1")
        .param(packId)
        .query(SUMMARY)
        .optional();
  }

  public List<DatasetSummaryDto> list(String packId) {
    return jdbc.sql(
            "SELECT "
                + SUMMARY_COLUMNS
                + " FROM season_datasets WHERE pack_id = ? ORDER BY version DESC")
        .param(packId)
        .query(SUMMARY)
        .list();
  }

  /** The dataset with the highest version for the pack, with its players in order. */
  public Optional<SeasonDatasetDto> latest(String packId) {
    return jdbc.sql("SELECT * FROM season_datasets WHERE pack_id = ? ORDER BY version DESC LIMIT 1")
        .param(packId)
        .query((rs, n) -> header(rs))
        .optional()
        .map(this::withPlayers);
  }

  public Optional<SeasonDatasetDto> find(UUID id) {
    return jdbc.sql("SELECT * FROM season_datasets WHERE id = ?")
        .param(id)
        .query((rs, n) -> header(rs))
        .optional()
        .map(this::withPlayers);
  }

  public Optional<SeasonPlayerDto> player(UUID datasetId, UUID playerId) {
    return jdbc.sql("SELECT * FROM season_players WHERE dataset_id = ? AND id = ?")
        .params(datasetId, playerId)
        .query(player)
        .optional();
  }

  private SeasonDatasetDto header(java.sql.ResultSet rs) throws SQLException {
    return new SeasonDatasetDto(
        rs.getObject("id", UUID.class),
        rs.getString("pack_id"),
        rs.getInt("version"),
        rs.getString("pack_version"),
        rs.getString("source_format"),
        Sql.instant(rs, "imported_at"),
        rs.getInt("player_count"),
        rs.getInt("rejected_count"),
        strings(rs.getArray("set_order")),
        List.of());
  }

  private SeasonDatasetDto withPlayers(SeasonDatasetDto header) {
    List<SeasonPlayerDto> players =
        jdbc.sql("SELECT * FROM season_players WHERE dataset_id = ? ORDER BY position")
            .param(header.id())
            .query(player)
            .list();
    return new SeasonDatasetDto(
        header.id(),
        header.packId(),
        header.version(),
        header.packVersion(),
        header.sourceFormat(),
        header.importedAt(),
        header.playerCount(),
        header.rejectedCount(),
        header.setOrder(),
        players);
  }

  /**
   * Provider player id to season player id for a dataset, in one query. A player without an id
   * skips, and so does an id shared by two players: it names no one, so nothing is credited to
   * either (the ingestion holds it as unmapped for an admin to map).
   */
  public java.util.Map<String, UUID> providerIndex(UUID datasetId) {
    var index = new java.util.HashMap<String, UUID>();
    jdbc.sql(
            "SELECT provider_player_id, min(id::text) AS id FROM season_players"
                + " WHERE dataset_id = ? AND provider_player_id IS NOT NULL"
                + " GROUP BY provider_player_id HAVING count(*) = 1")
        .param(datasetId)
        .query(
            (rs, n) -> {
              index.put(rs.getString("provider_player_id"), UUID.fromString(rs.getString("id")));
              return null;
            })
        .list();
    return index;
  }

  /**
   * The career stats of the given dataset players, in one query. A player with none is not in the
   * result.
   */
  public Map<UUID, Map<String, CareerRecordDto>> careerStats(Collection<UUID> playerIds) {
    var stats = new HashMap<UUID, Map<String, CareerRecordDto>>();
    if (playerIds.isEmpty()) {
      return stats;
    }
    template.query(
        con -> {
          PreparedStatement ps =
              con.prepareStatement(
                  "SELECT id, career_stats FROM season_players"
                      + " WHERE id = ANY (?) AND career_stats IS NOT NULL");
          ps.setArray(1, con.createArrayOf("uuid", playerIds.toArray()));
          return ps;
        },
        rs -> {
          stats.put(rs.getObject("id", UUID.class), career(rs.getString("career_stats")));
        });
    return stats;
  }

  /** The names of the given dataset players, in one query. An unknown id is not in the result. */
  public Map<UUID, String> names(Collection<UUID> playerIds) {
    var names = new HashMap<UUID, String>();
    if (playerIds.isEmpty()) {
      return names;
    }
    template.query(
        con -> {
          PreparedStatement ps =
              con.prepareStatement("SELECT id, name FROM season_players WHERE id = ANY (?)");
          ps.setArray(1, con.createArrayOf("uuid", playerIds.toArray()));
          return ps;
        },
        rs -> {
          names.put(rs.getObject("id", UUID.class), rs.getString("name"));
        });
    return names;
  }

  /** The pack a dataset version belongs to. */
  public Optional<String> packId(UUID datasetId) {
    return jdbc.sql("SELECT pack_id FROM season_datasets WHERE id = ?")
        .param(datasetId)
        .query(String.class)
        .optional();
  }
}
