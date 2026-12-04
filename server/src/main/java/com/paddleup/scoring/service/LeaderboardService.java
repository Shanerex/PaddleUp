package com.paddleup.scoring.service;

import com.paddleup.accounts.dto.UserId;
import com.paddleup.auction.service.AuctionResultsPort;
import com.paddleup.rooms.dto.RoomAccessDto;
import com.paddleup.rooms.dto.ScoringFranchiseDto;
import com.paddleup.rooms.dto.ScoringInputsDto;
import com.paddleup.rooms.dto.ScoringPlayerDto;
import com.paddleup.rooms.service.ScoringRoomPort;
import com.paddleup.scoring.dto.BreakdownDto;
import com.paddleup.scoring.dto.MatchFranchiseDto;
import com.paddleup.scoring.dto.MatchPlayerPointsDto;
import com.paddleup.scoring.dto.MatchRefDto;
import com.paddleup.scoring.dto.MatchViewDto;
import com.paddleup.scoring.dto.OwnerDto;
import com.paddleup.scoring.dto.PlayerMatchRowDto;
import com.paddleup.scoring.dto.PlayerMatchesDto;
import com.paddleup.scoring.dto.PlayerRefDto;
import com.paddleup.scoring.dto.PlayerSeasonDto;
import com.paddleup.scoring.dto.ScoredMatchDto;
import com.paddleup.scoring.dto.StandingRowDto;
import com.paddleup.scoring.dto.StandingsDto;
import com.paddleup.scoring.exception.MatchRefusedException;
import com.paddleup.scoring.model.MatchSummary;
import com.paddleup.scoring.model.PlayerSource;
import com.paddleup.scoring.model.PointsRow;
import com.paddleup.scoring.model.PointsTotal;
import com.paddleup.scoring.repository.MatchStatsRepository;
import com.paddleup.scoring.repository.PointsRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The season views of a room: standings, match results and the drill-down to one player's rule
 * lines. Every view is built at read time from the stored points rows and the auction owners, so
 * nothing is aggregated or cached and every recompute, manual save or clear shows on the next read.
 * It never calls a provider. Any member of the room reads, a Commissioner without a franchise
 * included; a non-member gets the rooms port's 404.
 */
@Service
public class LeaderboardService {

  private final ScoringRoomPort roomPort;
  private final AuctionResultsPort auction;
  private final MatchStatsRepository stats;
  private final PointsRepository points;
  private final Clock clock;

  LeaderboardService(
      ScoringRoomPort roomPort,
      AuctionResultsPort auction,
      MatchStatsRepository stats,
      PointsRepository points,
      Clock clock) {
    this.roomPort = roomPort;
    this.auction = auction;
    this.stats = stats;
    this.points = points;
    this.clock = clock;
  }

  /** Every franchise ranked by its season total; see {@link StandingRowDto}. */
  @Transactional(readOnly = true)
  public StandingsDto standings(UUID roomId, UserId user) {
    RoomAccessDto access = roomPort.access(roomId, user);
    Season season = season(roomId);
    List<StandingsCalculator.Row> rows =
        StandingsCalculator.standings(season.teams(), season.perMatch());
    Map<UUID, ScoringFranchiseDto> byId = new HashMap<>();
    season.franchises().forEach(f -> byId.put(f.id(), f));
    List<StandingRowDto> out = new ArrayList<>();
    for (StandingsCalculator.Row row : rows) {
      ScoringFranchiseDto f = byId.get(row.id());
      out.add(
          new StandingRowDto(
              f.id(),
              f.name(),
              f.shortName(),
              f.colour(),
              row.rank(),
              row.total(),
              row.last(),
              row.trend(),
              row.movement(),
              f.id().equals(access.franchiseId())));
    }
    return new StandingsDto(season.scored().size(), out);
  }

  /** The room's scored matches, newest first, with the caller's points and rank in each. */
  @Transactional(readOnly = true)
  public List<ScoredMatchDto> matches(UUID roomId, UserId user) {
    RoomAccessDto access = roomPort.access(roomId, user);
    Season season = season(roomId);
    Instant now = clock.instant();
    List<ScoredMatchDto> out = new ArrayList<>();
    for (int i = season.scored().size() - 1; i >= 0; i--) {
      ScoredMatch match = season.scored().get(i);
      BigDecimal mine = null;
      Integer rank = null;
      if (access.franchiseId() != null) {
        mine = match.points().getOrDefault(access.franchiseId(), BigDecimal.ZERO);
        rank = StandingsCalculator.rankIn(season.teams(), match.points()).get(access.franchiseId());
      }
      out.add(new ScoredMatchDto(ref(match.summary(), match.n(), now), mine, rank));
    }
    return out;
  }

  /**
   * One match: every franchise's points best first and the caller's players with points. A known
   * match with no stored rows answers empty lists; an unknown match is refused.
   */
  @Transactional(readOnly = true)
  public MatchViewDto match(UUID roomId, UserId user, String matchId) {
    RoomAccessDto access = roomPort.access(roomId, user);
    Season season = season(roomId);
    Instant now = clock.instant();
    int index = season.indexOf(matchId);
    if (index < 0) {
      throw MatchRefusedException.unknownMatch();
    }
    MatchRefDto ref = ref(season.all().get(index), index + 1, now);
    ScoredMatch scored = season.scoredMatch(matchId);
    if (scored == null) {
      return new MatchViewDto(ref, List.of(), List.of());
    }

    Map<UUID, Integer> scorers = new HashMap<>();
    List<MatchPlayerPointsDto> mine = new ArrayList<>();
    Map<UUID, ScoringPlayerDto> pool = new HashMap<>();
    roomPort.players(roomId).forEach(p -> pool.put(p.poolPlayerId(), p));
    for (PointsTotal t : season.totals()) {
      UUID owner = season.owners().get(t.poolPlayerId());
      if (!t.matchId().equals(matchId) || owner == null) {
        continue;
      }
      scorers.merge(owner, 1, Integer::sum);
      ScoringPlayerDto player = pool.get(t.poolPlayerId());
      if (owner.equals(access.franchiseId()) && player != null) {
        mine.add(
            new MatchPlayerPointsDto(
                player.poolPlayerId(), player.name(), player.role(), t.total()));
      }
    }
    mine.sort(
        Comparator.comparing(MatchPlayerPointsDto::points, Comparator.reverseOrder())
            .thenComparing(MatchPlayerPointsDto::name, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(MatchPlayerPointsDto::poolPlayerId));

    Map<UUID, Integer> ranks = StandingsCalculator.rankIn(season.teams(), scored.points());
    List<MatchFranchiseDto> franchises = new ArrayList<>();
    for (ScoringFranchiseDto f : season.franchises()) {
      franchises.add(
          new MatchFranchiseDto(
              f.id(),
              f.name(),
              f.shortName(),
              f.colour(),
              ranks.get(f.id()),
              scored.points().getOrDefault(f.id(), BigDecimal.ZERO),
              scorers.getOrDefault(f.id(), 0),
              f.id().equals(access.franchiseId())));
    }
    franchises.sort(
        Comparator.comparing(MatchFranchiseDto::points, Comparator.reverseOrder())
            .thenComparing(MatchFranchiseDto::name, String.CASE_INSENSITIVE_ORDER)
            .thenComparing(MatchFranchiseDto::name)
            .thenComparing(MatchFranchiseDto::franchiseId));
    return new MatchViewDto(ref, List.copyOf(franchises), List.copyOf(mine));
  }

  /** Season points of every player with a stored row, best first (the squad screen's PTS). */
  @Transactional(readOnly = true)
  public List<PlayerSeasonDto> seasonPoints(UUID roomId, UserId user) {
    roomPort.access(roomId, user);
    Season season = season(roomId);
    Map<UUID, BigDecimal> totals = new HashMap<>();
    Map<UUID, Integer> counts = new HashMap<>();
    for (PointsTotal t : season.totals()) {
      if (season.scoredMatch(t.matchId()) != null) {
        totals.merge(t.poolPlayerId(), t.total(), BigDecimal::add);
        counts.merge(t.poolPlayerId(), 1, Integer::sum);
      }
    }
    return totals.entrySet().stream()
        .map(e -> new PlayerSeasonDto(e.getKey(), e.getValue(), counts.get(e.getKey())))
        .sorted(
            Comparator.comparing(PlayerSeasonDto::total, Comparator.reverseOrder())
                .thenComparing(PlayerSeasonDto::poolPlayerId))
        .toList();
  }

  /** One player's scored matches, newest first, with the season total they add up to. */
  @Transactional(readOnly = true)
  public PlayerMatchesDto playerMatches(UUID roomId, UserId user, UUID poolPlayerId) {
    roomPort.access(roomId, user);
    ScoringPlayerDto player = poolPlayer(roomId, poolPlayerId);
    Season season = season(roomId);
    ScoringInputsDto inputs = roomPort.ruleInputs(roomId);
    Instant now = clock.instant();
    Map<String, PointsRow> stored = points.forPlayer(roomId, poolPlayerId);
    Map<String, PlayerSource> sources =
        stats.playerSources(roomId, inputs.datasetId(), poolPlayerId, player.sourcePlayerId());

    BigDecimal total = BigDecimal.ZERO;
    List<PlayerMatchRowDto> rows = new ArrayList<>();
    for (int i = season.scored().size() - 1; i >= 0; i--) {
      ScoredMatch match = season.scored().get(i);
      PointsRow row = stored.get(match.summary().matchId());
      if (row == null) {
        continue;
      }
      PlayerSource source = sources.get(match.summary().matchId());
      String chip = source == null ? null : MatchChips.ofPlayer(source.provider(), source.manual());
      rows.add(new PlayerMatchRowDto(ref(match.summary(), match.n(), now), row.total(), chip));
      total = total.add(row.total());
    }
    return new PlayerMatchesDto(
        new PlayerRefDto(player.poolPlayerId(), player.name(), player.role()),
        owner(season, poolPlayerId),
        total,
        List.copyOf(rows));
  }

  /** One player in one match with the rule lines that made the points; see {@link BreakdownDto}. */
  @Transactional(readOnly = true)
  public BreakdownDto breakdown(UUID roomId, UserId user, String matchId, UUID poolPlayerId) {
    roomPort.access(roomId, user);
    Season season = season(roomId);
    int index = season.indexOf(matchId);
    if (index < 0) {
      throw MatchRefusedException.unknownMatch();
    }
    ScoringPlayerDto player = poolPlayer(roomId, poolPlayerId);
    MatchRefDto ref = ref(season.all().get(index), index + 1, clock.instant());
    PlayerRefDto who = new PlayerRefDto(player.poolPlayerId(), player.name(), player.role());
    OwnerDto owner = owner(season, poolPlayerId);
    PointsRow row = points.find(roomId, matchId, poolPlayerId).orElse(null);
    if (row == null) {
      return new BreakdownDto(ref, who, owner, null, List.of(), null);
    }
    PlayerSource source =
        stats
            .playerSources(
                roomId,
                roomPort.ruleInputs(roomId).datasetId(),
                poolPlayerId,
                player.sourcePlayerId())
            .get(matchId);
    String chip = source == null ? null : MatchChips.ofPlayer(source.provider(), source.manual());
    return new BreakdownDto(ref, who, owner, row.total(), List.copyOf(row.lines()), chip);
  }

  // ---- shared read model ----

  private ScoringPlayerDto poolPlayer(UUID roomId, UUID poolPlayerId) {
    return roomPort.players(roomId).stream()
        .filter(p -> p.poolPlayerId().equals(poolPlayerId))
        .findFirst()
        .orElseThrow(MatchRefusedException::unknownPlayer);
  }

  /** The franchise that owns the player; null when none does. */
  private static OwnerDto owner(Season season, UUID poolPlayerId) {
    UUID id = season.owners().get(poolPlayerId);
    return season.franchises().stream()
        .filter(f -> f.id().equals(id))
        .findFirst()
        .map(f -> new OwnerDto(f.id(), f.name(), f.shortName(), f.colour()))
        .orElse(null);
  }

  private static MatchRefDto ref(MatchSummary m, int n, Instant now) {
    return new MatchRefDto(m.matchId(), n, m.label(), m.startsAt(), MatchChips.of(m, now));
  }

  /** A scored match: its place in the whole dataset and the points each franchise made in it. */
  private record ScoredMatch(MatchSummary summary, int n, Map<UUID, BigDecimal> points) {}

  /**
   * The room's stored points arranged for the views: the scored matches in play order with the
   * points of each franchise, and every dataset match for the ones with no rows.
   */
  private record Season(
      List<ScoringFranchiseDto> franchises,
      Map<UUID, UUID> owners,
      List<MatchSummary> all,
      List<ScoredMatch> scored,
      List<PointsTotal> totals) {

    List<StandingsCalculator.Team> teams() {
      return franchises.stream().map(f -> new StandingsCalculator.Team(f.id(), f.name())).toList();
    }

    int indexOf(String matchId) {
      for (int i = 0; i < all.size(); i++) {
        if (all.get(i).matchId().equals(matchId)) {
          return i;
        }
      }
      return -1;
    }

    ScoredMatch scoredMatch(String matchId) {
      return scored.stream()
          .filter(m -> m.summary().matchId().equals(matchId))
          .findFirst()
          .orElse(null);
    }

    List<Map<UUID, BigDecimal>> perMatch() {
      return scored.stream().map(ScoredMatch::points).toList();
    }
  }

  private Season season(UUID roomId) {
    ScoringInputsDto inputs = roomPort.ruleInputs(roomId);
    List<ScoringFranchiseDto> franchises = roomPort.franchises(roomId);
    Map<UUID, UUID> owners = auction.owners(roomId);
    List<PointsTotal> totals = points.totalsByRoom(roomId);

    Set<String> withRows = new HashSet<>();
    Map<String, Map<UUID, BigDecimal>> byMatch = new HashMap<>();
    for (PointsTotal t : totals) {
      withRows.add(t.matchId());
      UUID owner = owners.get(t.poolPlayerId());
      if (owner != null) {
        byMatch
            .computeIfAbsent(t.matchId(), k -> new HashMap<>())
            .merge(owner, t.total(), BigDecimal::add);
      }
    }
    List<MatchSummary> all =
        inputs.datasetId() == null ? List.of() : stats.matchSummaries(roomId, inputs.datasetId());
    List<ScoredMatch> scored = new ArrayList<>();
    for (int i = 0; i < all.size(); i++) {
      MatchSummary m = all.get(i);
      if (withRows.contains(m.matchId())) {
        scored.add(new ScoredMatch(m, i + 1, byMatch.getOrDefault(m.matchId(), Map.of())));
      }
    }
    return new Season(franchises, owners, all, scored, totals);
  }
}
