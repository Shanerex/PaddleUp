package com.paddleup.scoring.controller;

import com.paddleup.accounts.service.CurrentUser;
import com.paddleup.scoring.dto.BreakdownDto;
import com.paddleup.scoring.dto.MatchViewDto;
import com.paddleup.scoring.dto.PlayerMatchesDto;
import com.paddleup.scoring.dto.PlayerSeasonDto;
import com.paddleup.scoring.dto.ScoredMatchDto;
import com.paddleup.scoring.dto.StandingsDto;
import com.paddleup.scoring.service.LeaderboardService;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The room's season views, read-only: standings, scored matches, one match, player season points, a
 * player's matches and one player's breakdown in one match. Any member reads.
 */
@RestController
@RequestMapping("/api/rooms/{roomId}/scoring")
class LeaderboardController {

  private final CurrentUser currentUser;
  private final LeaderboardService leaderboard;

  LeaderboardController(CurrentUser currentUser, LeaderboardService leaderboard) {
    this.currentUser = currentUser;
    this.leaderboard = leaderboard;
  }

  @GetMapping("/standings")
  StandingsDto standings(@PathVariable UUID roomId) {
    return leaderboard.standings(roomId, currentUser.require());
  }

  @GetMapping("/results")
  List<ScoredMatchDto> results(@PathVariable UUID roomId) {
    return leaderboard.matches(roomId, currentUser.require());
  }

  @GetMapping("/results/{matchId}")
  MatchViewDto result(@PathVariable UUID roomId, @PathVariable String matchId) {
    return leaderboard.match(roomId, currentUser.require(), matchId);
  }

  @GetMapping("/players")
  List<PlayerSeasonDto> players(@PathVariable UUID roomId) {
    return leaderboard.seasonPoints(roomId, currentUser.require());
  }

  @GetMapping("/players/{poolPlayerId}/matches")
  PlayerMatchesDto playerMatches(@PathVariable UUID roomId, @PathVariable UUID poolPlayerId) {
    return leaderboard.playerMatches(roomId, currentUser.require(), poolPlayerId);
  }

  @GetMapping("/results/{matchId}/players/{poolPlayerId}")
  BreakdownDto breakdown(
      @PathVariable UUID roomId, @PathVariable String matchId, @PathVariable UUID poolPlayerId) {
    return leaderboard.breakdown(roomId, currentUser.require(), matchId, poolPlayerId);
  }
}
