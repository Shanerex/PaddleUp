package com.paddleup.scoring.service;

import static org.mockito.Mockito.when;

import com.paddleup.auction.service.AuctionResultsPort;
import com.paddleup.rooms.dto.ScoringPlayerDto;
import com.paddleup.scoring.ScoringIT;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * A room on the cricket dataset with a Commissioner who owns no franchise and two managers (two
 * franchises), three dataset matches (m1 to m3, a day apart) and stored points written straight to
 * the table, so a test names exactly the rows it reads. The auction results port is mocked so a
 * test says who owns each player.
 */
abstract class LeaderboardIT extends ScoringIT {

  @MockitoBean protected AuctionResultsPort auctionResults;

  @Autowired protected LeaderboardService leaderboard;

  protected Person manager2;
  protected UUID franchise1;
  protected UUID franchise2;
  protected List<ScoringPlayerDto> pool;
  private final Map<UUID, UUID> owners = new HashMap<>();

  @BeforeEach
  void leaderboardRoom() {
    manager2 = insertManager(roomId.toString(), "teal");
    franchise1 = franchiseOf(manager);
    franchise2 = franchiseOf(manager2);
    pool = port.players(roomId);
    matches.upsertMatch(datasetId, "m2", START.plus(Duration.ofDays(1)));
    matches.upsertMatch(datasetId, "m3", START.plus(Duration.ofDays(2)));
    clock.freeze(START.plus(Duration.ofDays(10)));
    owners.clear();
    when(auctionResults.owners(roomId)).thenAnswer(i -> Map.copyOf(owners));
  }

  protected UUID franchiseOf(Person who) {
    return jdbc.queryForObject(
        "SELECT id FROM franchises WHERE room_id = ? AND owner_user_id = ?",
        UUID.class,
        roomId,
        userId(who));
  }

  protected void own(UUID franchise, ScoringPlayerDto... players) {
    for (ScoringPlayerDto p : players) {
      owners.put(p.poolPlayerId(), franchise);
    }
  }

  /** Stores one points row (no rule lines) as a recompute would. */
  protected void points(String match, ScoringPlayerDto p, String total) {
    jdbc.update(
        "INSERT INTO scoring_points (room_id, match_id, pool_player_id, total, lines,"
            + " rule_set_version, computed_at) VALUES (?, ?, ?, ?::numeric, '[]'::jsonb, 1, now())"
            + " ON CONFLICT (room_id, match_id, pool_player_id)"
            + " DO UPDATE SET total = EXCLUDED.total",
        roomId,
        match,
        p.poolPlayerId(),
        total);
  }

  protected void clearPoints(String match) {
    jdbc.update("DELETE FROM scoring_points WHERE room_id = ? AND match_id = ?", roomId, match);
  }
}
