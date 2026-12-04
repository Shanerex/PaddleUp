---
status: final
---
# Review: 2026-11-02-14-leaderboard

## QA
Ran `make test`: exit 0 (all Leaderboard ITs, web vitest 59 files / 670 tests). `scripts/check-agnostic.sh` exit 0. Not re-run in QA: Playwright e2e and `make lint` (state.md logs e2e 6 pass, lint green).
- AC-1 pass: StandingsCalculatorTest, LeaderboardStandingsIT owned-sum, PointsReadsIT; trend cap 6 and movement covered.
- AC-2 pass: LeaderboardStandingsIT unowned player adds nothing.
- AC-3 pass: LeaderboardStandingsIT manual-only with ingestion off.
- AC-4 pass: StandingsCalculatorTest tie cases; LeaderboardMatchViewIT tie by name.
- AC-5 pass: StandingsCalculatorTest movement null after one match, latest-only.
- AC-6 pass: LeaderboardConsistencyIT byte-identical after double recompute; save then clear changes standings.
- AC-7 pass: LeaderboardApiIT member 200, non-member 404, anon 401 on all six GETs.
- AC-8 pass: LeaderboardMatchesIT order/chip/empty; matches-view.test matchesEmpty.
- AC-9 pass: LeaderboardMatchViewIT sum equals owned rows; match-view.test.
- AC-10 pass: LeaderboardBreakdownIT lines sum, null total, unknown ids 404.
- AC-11 pass: e2e chain standings > squad > playerMatches > breakdown, numbers equal per hop (spec read, not re-run).
- AC-12 pass, weak: e2e tab B refetches on focus; tab A save is a direct PUT, not via the stat screen. Hook unit tests cover focus/visibility.
- AC-13 pass: use-scoring-read.test loading/error/retry; e2e forced 500 then Try again recovers.
- AC-14 pass: LeaderboardPlayersIT rows sum to season total, newest first.
- AC-15 pass: S1 all 0 rank 1; tab hidden/shown; phone reaches tab by link only (bottom tab bar deferred).
- AC-16 pass: LeaderboardStubPackIT runs every view on stub pack; check-agnostic clean.
- AC-17 pass with noted gap: 7 screens match mocks at 390/1440; phone bottom tab bar absent, deferred to a later spec by Shanerex.
- AC-18 pass: `make test` exit 0; lint green per state.md.
- T-1..T-22: all ticked, each maps to a test or artifact.
- Nit: breakdown label "appearance" renders lowercase (pack data, not core).

## Security
Scope: working tree and untracked files vs main (no branch commits yet).
- Authz checked: six GETs resolve caller, LeaderboardService calls `roomPort.access` before any read; non-members 404.
- Cross-room checked: queries keyed by path roomId; foreign player/match 404.
- Injection checked: new SQL in MatchStatsRepository and PointsRepository fully parameterised.
- Exposure checked: only points, names, roles, rule lines (member-visible per R-8).
- Web checked: path segments encoded, no raw HTML.
- No findings.

## Verdict
pass. Blocking: none. Deferred: phone bottom tab bar (AC-15/AC-17 phone nav) to a later spec.
