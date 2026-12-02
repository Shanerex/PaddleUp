---
status: final
---
# Plan: 2026-11-02-14-leaderboard

## Approach
- New read-only `LeaderboardService` in scoring builds every view at read time from `scoring_points` (R-3), owners from `auction.service.AuctionResultsPort.owners` (R-2) and franchises/pool from `rooms.service.ScoringRoomPort`. No stored aggregate, so recompute, manual save/clear and rule edits show on the next read and repeat reads are identical (R-11, AC-6).
- Rank, movement, last and trend come from one pure, deterministic calculator over (match, franchise, points) (R-1, R-4; AC-1, AC-4, AC-5).
- Six GETs under `/api/rooms/{roomId}/scoring/...`, member-gated through `ScoringRoomPort.access` (R-8, R-10; AC-7). No migration.
- Web: one Next route per screen (deep links, new tab, back button for AC-11/AC-12), one fetch hook with refetch on focus/visibility and the Room `loading`/`loadError` states (R-11; AC-12, AC-13).

## Options considered
- A (chosen, Q1): aggregate at read time in Java. Always consistent with stored rows, no invalidation; cost ~O(points rows per room), small (8 franchises x ~74 matches x ~25 players).
- B: stored `scoring_standings` table (V16) rewritten by every recompute. Fast reads; extra write path that every recompute, clear and rule edit must keep in step (AC-6 risk).
- C: SQL window-function views. Less Java; ranks/ties/movement in SQL are hard to unit test and the sport-agnostic logic splits across layers.
- Routing (Q2): one route per screen chosen over one in-memory page, so deep links, new tab and back work.

## Design
Server, package `com.paddleup.scoring`:
- `repository.PointsRepository`: add `totalsByRoom(roomId)` -> `List<PointsTotal(matchId, poolPlayerId, total)>` (no lines), and `forPlayer(roomId, poolPlayerId)` -> `List<PointsRow>` with match id.
- `model.PointsTotal` record; `PointsRow` stays.
- `repository.MatchStatsRepository`: add `playerSources(roomId, datasetId, poolPlayerId, sourcePlayerId)` -> per match `{provider, manual}` flags, one query.
- `service.MatchChips`: add `ofPlayer(boolean provider, boolean manual)` (PROVIDER, MANUAL, PROVIDER_MANUAL); `ManualStatsService.matchPlayers` switches to it (no behaviour change).
- `service.StandingsCalculator` (pure, package-private, like `PointsEvaluator`): input = scored matches in play order (starts_at, match_id) and per match the franchise totals; output per franchise rank (shared 1,1,3, by name), total, last, trend (last <= 6 scored matches, oldest first), movement (rank before the latest scored match minus rank now; null with < 2 matches). Also `rankIn(match)` for per-match franchise rank. BigDecimal sums, scale kept as stored.
- `service.LeaderboardService` (`@Transactional(readOnly = true)`, each method calls `roomPort.access` first):
  - `standings(roomId, user)` -> `StandingsDto(matchesScored, rows)`; with no rows every franchise 0, rank 1, empty trend, null movement (R-13).
  - `matches(roomId, user)` -> `List<ScoredMatchDto>`: matches with any stored row, newest first; `n` = play-order number as spec 12, chip = `MatchChips.of`, caller's franchise points and match rank (null without franchise) (R-5).
  - `match(roomId, user, matchId)` -> `MatchViewDto(match, franchises[], mine[])`: franchise points best first (tie by name) and count of owned players with a stored row; `mine` = caller's players with a row; empty `mine` when no franchise (R-6). Unknown match 404 (`MatchRefusedException.unknownMatch`); known but unscored -> empty lists (S4).
  - `seasonPoints(roomId, user)` -> `List<PlayerSeasonDto(poolPlayerId, total, matches)>` for the squad screen (R-7).
  - `playerMatches(roomId, user, poolPlayerId)` -> `PlayerMatchesDto(player, owner, seasonTotal, rows[match, points, chip])`, newest first (R-12). Unknown player 404.
  - `breakdown(roomId, user, matchId, poolPlayerId)` -> `BreakdownDto(match, player, owner, total|null, lines, chip|null)` (R-9).
- `dto`: `StandingsDto`, `StandingRowDto`, `ScoredMatchDto`, `MatchViewDto`, `MatchFranchiseDto`, `MatchPlayerPointsDto`, `PlayerSeasonDto`, `PlayerMatchesDto`, `PlayerMatchRowDto`, `BreakdownDto`; reuse `OwnerDto`, `PointsLineDto`. `@Schema(requiredMode)` as existing dtos. Role is the pack role id; labels come from stored lines (R-10).
- `controller.LeaderboardController` at `/api/rooms/{roomId}/scoring`: `GET /standings`, `GET /results`, `GET /results/{matchId}`, `GET /players`, `GET /players/{poolPlayerId}/matches`, `GET /results/{matchId}/players/{poolPlayerId}`. (`/results` avoids the existing `/scoring/matches/{id}/points`.)
- No provider or `IngestionService` call on any read path (AC-3).

Web (`web/src`):
- `api/client.ts`: types from regenerated OpenAPI + six getters.
- `rooms/leaderboard.ts`: pure formatters (movement text/ink, trend bar heights, chip label) with Vitest.
- `rooms/use-scoring-read.ts`: fetch hook; refetch on `focus` and `visibilitychange` when visible; exposes loading / error / retry.
- `app/rooms/[roomId]/room-frame.tsx`: `RoomNav` gains `standings`, `matches`; Standings item only when `matchesScored > 0` (R-13), Matches item always (S1 shows `matchesEmpty`).
- Routes: `standings/page.tsx`, `matches/page.tsx`, `matches/[matchId]/page.tsx`, `matches/[matchId]/players/[poolPlayerId]/page.tsx` (breakdown), `players/[poolPlayerId]/page.tsx` (playerMatches); views + `leaderboard.module.css` using design tokens, DM Mono tabular for numbers.
- `squads/squad-panel.tsx`: SEASON PTS tile and per-player PTS column from `GET /players`, each player linking to playerMatches; standings row links to `squads?franchise=<id>` (R-7).
- Neutral wording (Q3): match view shows "n scored" (not the mock's sport term), Matches nav icon `scoreboard`, any price via the room's pack money formatting (`rooms/money.ts`); the mocks are patched to match (T-22).
- Deferred (Q4): breakdown actions "Something's off" and "Override stats" are left out; orchestrator logs them in state.md.

Design refs: Room `standings`, `matches`, `matchesEmpty`, `match`, `breakdown`, `squad`, `loading`, `loadError` in docs/design/source/Room.dc.html; Room `playerMatches` (to be drawn there and approved before T-13).

## Architecture changes
Patch for docs/knowledge/architecture.md, Scoring section (human approves; not a task):
```
+ - Standings, match views, player matches and breakdowns are computed at read time from
+   `scoring_points` and auction owners (`AuctionResultsPort`); nothing aggregated is stored, so
+   every write shows on the next read. Reads never call a provider. Ranks share on ties (1,1,3),
+   then by franchise name.
```

## Risks
- Read cost grows with rows per room: single indexed query on the PK prefix (room_id); revisit with B if p95 > 200 ms.
- `AuctionResultsPort.owners` replays the auction log on first read after boot: already used by spec 12; Testcontainers test covers a room with no auction (all 0).
- Sport terms in the mocks: code uses neutral words/icon and pack money; T-22 patches the mocks; `check-agnostic.sh` guards (AC-16).
- playerMatches mock not approved yet: T-13 is blocked until it is; all server work and other screens proceed.
- Flyway: no migration planned. If one appears, use V16 (V15 is taken by the parallel lot-stats branch); the second branch to merge renames per docs/roadmap.md.
- BigDecimal scale drift could break "byte-identical" (AC-6): sums keep stored scale; test compares JSON bodies.
