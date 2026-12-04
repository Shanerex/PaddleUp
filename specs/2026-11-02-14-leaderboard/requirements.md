---
status: final
---
# Requirements: 2026-11-02-14-leaderboard
## Problem
Room members check the morning after a match who is ahead and why. Points are stored per player per match (specs 11, 12) but nothing aggregates or shows them. Standings, a match view and a drill-down to the rule lines (FR-82, FR-90, FR-91) make every total checkable, which ends disputes.

## Requirements
- R-1: Standings (FR-90): per franchise rank, season total, last-match points, points of its last 6 scored matches (trend) and rank movement vs the rank before the latest scored match.
- R-2: A franchise total is the sum of stored points rows (`scoring_points`) of the players in its squad; pool players no franchise owns count for nobody.
- R-3: A match counts once it has stored points rows, from manual entry, provider data or both. Reads use stored rows only: no provider call, so standings work with ingestion off.
- R-4: Tied totals share a rank (1,1,3) and are listed by franchise name. No purse tie-break.
- R-5: Match list: scored matches newest first, each with n, label, start time, source chip (as spec 12), the caller's franchise points and its rank in that match. Empty list shows `matchesEmpty`.
- R-6: Match view (FR-91): every franchise's points in that match, best first, with its count of players that scored; plus the caller's players with points, each linking to R-9. A caller without a franchise sees no "your players" card.
- R-7: Drill-down: standings row > franchise (Room `squad`, adds each player's season points) > player's matches (R-12) > breakdown (R-9). Every hop's number equals the sum of the next hop's numbers.
- R-8: Franchise and player points are visible to every room member (squads are public), a Commissioner without a franchise included. Non-members get 404.
- R-9: Breakdown (FR-82): one player in one match: rule lines (label, points) from the stored row, total, source chip (provider, manual, or both). A player with no stored row shows "No points recorded".
- R-10: Read-only REST in the scoring module with typed DTOs and OpenAPI; no WebSocket. Labels, roles and stats come from the pack; no core code or UI string names a sport, role, stat or currency.
- R-11: Every change to stored points (recompute, manual save, override clear, rule edit) shows on the next read; a visible tab refetches on focus. Loading and load-error use Room `loading` and `loadError`.
- R-12: Player's matches (`playerMatches`): the player's scored matches newest first, each with its points and source chip, linking to R-9, plus the season total. Needs the screen drawn and approved first.
- R-13: The Standings tab shows whenever the room has any stored points, in any room state; with none the tab is hidden and the standings API answers every franchise 0 at rank 1.

## State x entry point
Scoring state against entry point (room state does not gate reads). Every cell is covered by an AC.
| State | Standings tab / API | Matches, match, playerMatches, breakdown |
|---|---|---|
| S1 no stored points (any room state) | tab hidden; API all 0, rank 1, no trend | `matchesEmpty`; breakdown "No points recorded" |
| S2 one match scored | full rows; movement "-" | list, match, playerMatches, breakdown |
| S3 two or more scored | full rows, movement, trend | same |
| S4 all stats of a match cleared | match leaves list, totals drop; back to S1 if last | match view empty; breakdown "No points recorded" |
| S5 room completed | frozen, no writes | read-only, same screens |

## Acceptance criteria
- AC-1: GET standings returns every franchise with rank, total, last, trend (at most 6) and movement; total equals the sum of its squad's stored rows (R-1, R-2).
- AC-2: Pool players without an owner add nothing to any total (R-2).
- AC-3: With `paddleup.ingestion.enabled=false` and only manual entries, standings are non-zero; reads call no provider code (R-3).
- AC-4: Two franchises on equal totals share a rank, the next rank skips (1,1,3), and they list by name (R-4).
- AC-5: Movement after the second scored match is the rank change vs after the first; after one match every row shows "-" (R-1).
- AC-6: Running recompute twice, or recomputeRoom, leaves standings byte-identical; a manual save then a clear changes them on the next read (R-11).
- AC-7: A member gets 200 and a non-member 404 on every endpoint; a Commissioner without a franchise reads all of them (R-8).
- AC-8: The match list orders newest first and each row's chip matches spec 12; zero scored matches renders `matchesEmpty` (R-5).
- AC-9: Match view franchise points sum to the match's stored rows of owned players; the caller's players link to their breakdown (R-6).
- AC-10: Breakdown lines sum to the total shown; no stored row renders "No points recorded" and an unknown match or player 404s (R-9).
- AC-11: In a browser (Playwright) the chain standings > franchise > playerMatches > breakdown works, and the numbers agree at each hop (R-7).
- AC-12: Saving a stat sheet in tab A changes tab B's standings after focus, with no reload (R-11).
- AC-13: Loading and error states render the Room `loading` and `loadError` screens and a retry recovers (R-11).
- AC-14: playerMatches lists only the player's scored matches, newest first; its rows sum to the season total shown on `squad` (R-12).
- AC-15: With no stored points the tab is hidden and the API returns all franchises 0 at rank 1; after the first scored match, in a room in any state, the tab shows (R-13).
- AC-16: The stub football pack runs the same screens with zero core changes and no sport term in web or core strings (R-10).
- AC-17: Standings, matches, `matchesEmpty`, match, playerMatches and breakdown match their Room mocks at 390 and 1440 (R-1, R-5, R-6, R-9, R-12).
- AC-18: `make test` and `make lint` pass.

## Design refs
Room `standings`, `matches`, `matchesEmpty`, `match`, `breakdown`, `squad`, `loading`, `loadError`; Room `playerMatches` (to be drawn, approval pending). `offline` belongs to spec 15.

## Out of scope
- Offline standings and caching (FR-111, spec 15); player leaderboard (FR-92, spec 20); awards (FR-93); push (FR-100).
- Provider ingestion changes and the App Admin score-file import; a Commissioner tie-break setting.
- Final place on Home Past seasons items: deferred again (needs drawing in Home source; orchestrator logs it in state.md).
- Stat summary line under a player's name, "See fixtures" button, trades and captains (FR-62, FR-73).
