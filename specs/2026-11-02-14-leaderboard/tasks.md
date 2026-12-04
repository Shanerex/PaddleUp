---
status: final
---
# Tasks: 2026-11-02-14-leaderboard

## Tasks
<!-- Each task cites at least one existing AC. Tick to - [x] when done. -->
- [x] T-1 (AC-1, AC-4, AC-5): `StandingsCalculator` pure class with unit tests: totals, shared rank 1,1,3 by name, last, trend <= 6 oldest first, movement null after one match and rank delta after two, per-match rank.
- [x] T-2 (AC-1, AC-2, AC-6): `PointsRepository.totalsByRoom` and `forPlayer`, `model.PointsTotal`; repository test on Testcontainers.
- [x] T-3 (AC-8, AC-10, AC-14): `MatchChips.ofPlayer` and `MatchStatsRepository.playerSources`; `ManualStatsService.matchPlayers` uses `ofPlayer` (spec 12 tests stay green).
- [x] T-4 (AC-1, AC-2, AC-3, AC-15): `LeaderboardService.standings` + dtos + `GET /scoring/standings`; tests: owned-only sums, unowned pool player adds nothing, S1 all 0 rank 1, manual-only with `paddleup.ingestion.enabled=false` non-zero and no provider bean called.
- [x] T-5 (AC-8): `LeaderboardService.matches` + `GET /scoring/results`: scored only, newest first, n and chip as spec 12, caller points and match rank (null without franchise).
- [x] T-6 (AC-9): `LeaderboardService.match` + `GET /scoring/results/{matchId}`: franchise points best first, scorer count, caller's players; sum equals owned stored rows; unknown match 404; cleared match empty.
- [x] T-7 (AC-14): `seasonPoints` + `GET /scoring/players`, `playerMatches` + `GET /scoring/players/{id}/matches`: scored matches newest first, rows sum to season total; unknown player 404.
- [x] T-8 (AC-10): `breakdown` + `GET /scoring/results/{matchId}/players/{id}`: lines sum to total, player chip, no row gives null total, unknown match or player 404.
- [x] T-9 (AC-7): controller test over all six GETs: member 200, non-member 404, Commissioner without franchise 200 (empty `mine`, null caller rank).
- [x] T-10 (AC-6, AC-15): integration test: recompute twice and recomputeRoom leave every endpoint's JSON byte-identical; manual save then clear changes standings on next read; first scored match flips `matchesScored` in a completed room.
- [x] T-11 (AC-13, AC-12): web: regenerate OpenAPI types, six getters in `api/client.ts`, `rooms/leaderboard.ts` formatters and `rooms/use-scoring-read.ts` (focus/visibility refetch, loading, error, retry) with Vitest.
- [x] T-12 (AC-15, AC-1, AC-17): `RoomFrame` Standings (only when `matchesScored > 0`) and Matches nav items (neutral `scoreboard` icon); `standings` page per Room `standings`, rows link to the squad. Design refs: Room `standings`, `loading`, `loadError`.
- [x] T-13 (AC-7, AC-14, AC-17): BLOCKED until Room `playerMatches` is drawn in docs/design/source/Room.dc.html and approved: `players/[poolPlayerId]` page with rows linking to breakdown and season total. Design refs: Room `playerMatches`, `loading`, `loadError`.
- [x] T-14 (AC-14, AC-17): squad panel: SEASON PTS tile and per-player PTS from `GET /scoring/players`, player rows link to playerMatches; franchise preselected from `?franchise=`. Design refs: Room `squad`.
- [x] T-15 (AC-8, AC-17): `matches` page with `matchesEmpty` for none; rows show n, label, time, chip, caller points and rank. Design refs: Room `matches`, `matchesEmpty`, `loading`, `loadError`.
- [x] T-16 (AC-9, AC-16, AC-17): `matches/[matchId]` page: franchise list with "n scored" and "your players" card (hidden without franchise) linking to breakdown. Design refs: Room `match`, `loading`, `loadError`.
- [x] T-17 (AC-10, AC-16, AC-17): breakdown page: lines, total, chip, "No points recorded", price via pack money formatting; no "Something's off" / "Override stats" actions (deferred). Design refs: Room `breakdown`, `loading`, `loadError`.
- [x] T-18 (AC-16): run the leaderboard service and web view tests against the stub football pack; `check-agnostic.sh` clean on new code.
- [x] T-19 (AC-11, AC-12, AC-13): Playwright (make dev): chain standings > squad > playerMatches > breakdown with matching numbers; tab A save refreshes tab B on focus; forced load error then retry recovers; new tab deep link.
- [x] T-20 (AC-17): after T-22, screenshots of standings, matches, matchesEmpty, match, playerMatches, breakdown beside their mocks at 390 and 1440; fix drift.
- [x] T-21 (AC-18): `make test` and `make lint` green; README API section lists the new endpoints.
- [x] T-22 (AC-16, AC-17): patch the season screens in docs/design/source/Room.dc.html to match code: neutral "scored" term for the sport-specific one, `scoreboard` icon for the Matches nav, prices in pack money format; drop the deferred breakdown actions.
