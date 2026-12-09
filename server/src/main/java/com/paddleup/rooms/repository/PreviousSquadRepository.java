package com.paddleup.rooms.repository;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** A room's previous squads: which pool player belongs to which franchise, and its custom cost. */
@Repository
public class PreviousSquadRepository {

  /** One stored row. */
  public record Row(UUID franchiseId, UUID playerId, Long customCost) {}

  private final JdbcClient jdbc;

  public PreviousSquadRepository(JdbcClient jdbc) {
    this.jdbc = jdbc;
  }

  /** Every row of the room, by franchise then pick order. */
  public List<Row> byRoom(UUID roomId) {
    return jdbc.sql(
            "SELECT franchise_id, pool_player_id, custom_cost FROM room_previous_squads"
                + " WHERE room_id = ? ORDER BY franchise_id, position")
        .param(roomId)
        .query(
            (rs, n) ->
                new Row(
                    rs.getObject("franchise_id", UUID.class),
                    rs.getObject("pool_player_id", UUID.class),
                    rs.getObject("custom_cost", Long.class)))
        .list();
  }

  /** The room's rows grouped by franchise, in pick order. */
  public Map<UUID, List<Row>> grouped(UUID roomId) {
    Map<UUID, List<Row>> out = new LinkedHashMap<>();
    byRoom(roomId)
        .forEach(
            r -> out.computeIfAbsent(r.franchiseId(), k -> new java.util.ArrayList<>()).add(r));
    return out;
  }

  /** The franchise that already holds this player in its previous squad, if any. */
  public java.util.Optional<UUID> holder(UUID roomId, UUID playerId) {
    return jdbc.sql(
            "SELECT franchise_id FROM room_previous_squads WHERE room_id = ? AND pool_player_id = ?")
        .params(roomId, playerId)
        .query(UUID.class)
        .optional();
  }

  public void deleteFranchise(UUID roomId, UUID franchiseId) {
    jdbc.sql("DELETE FROM room_previous_squads WHERE room_id = ? AND franchise_id = ?")
        .params(roomId, franchiseId)
        .update();
  }

  public void insert(UUID roomId, UUID franchiseId, UUID playerId, Long customCost, int position) {
    jdbc.sql(
            "INSERT INTO room_previous_squads (room_id, franchise_id, pool_player_id,"
                + " custom_cost, position) VALUES (?, ?, ?, ?, ?)")
        .params(roomId, franchiseId, playerId, customCost, position)
        .update();
  }

  public int count(UUID roomId) {
    return jdbc.sql("SELECT count(*) FROM room_previous_squads WHERE room_id = ?")
        .param(roomId)
        .query(Integer.class)
        .single();
  }

  /** True when the player is in any franchise's previous squad. */
  public boolean contains(UUID roomId, UUID playerId) {
    return holder(roomId, playerId).isPresent();
  }
}
