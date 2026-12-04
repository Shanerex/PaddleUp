---
feature: 2026-11-02-14-leaderboard
phase: done
status: approved
g1: approved:Shanerex:2026-11-30
g2: approved:Shanerex:2026-12-01
g3: approved:Shanerex:2026-12-01
bump: minor
next: open a PR; a human merges
---
# State: 2026-11-02-14-leaderboard

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-11-02 intake: pre-seeded from docs/PaddleUp_PRD.md; scope FR-82, FR-90, FR-91; module scoring, web; depends on 10-squads, 12-manual-stat-entry; who: all room members.
- 2026-11-02 intake: done-when: standings show rank, total, trend, movement; match view per franchise; drill-down leaderboard > franchise > player > match > breakdown.
- 2026-11-10 intake: deferred from 2026-11-09-home-redesign (R-12): final place on Home Past seasons items.
- 2026-11-30 requirements: Q1 draw Room playerMatches (approval before tasks); Q2 Home Past seasons deferred; Q3 shared rank 1,1,3 by name; Q4 tab shows once any points exist. g1 approved by Shanerex.
- 2026-12-01 plan: read-time compute, route per screen, neutral terms + mock patch task; g2 approved by Shanerex; build started (rx:dev).
- 2026-12-01 plan: deferred to a later spec: breakdown actions "Something's off" and "Override stats".
- 2026-12-01 build: summary: T-1..T-19, T-21, T-22 done (StandingsCalculator, LeaderboardService, six GETs, ITs incl. stub pack); deviations: forPlayer returns Map<matchId, PointsRow>, extra dtos MatchRefDto/PlayerRefDto/PlayerMatchRowDto and model PlayerSource, breakdown price from getAuction squads; IngestionService.java:198 comment reworded for lint; Room playerMatches/playerMatchesEmpty drawn and approved by Shanerex; T-20 resumed once :8099 served.
- 2026-12-01 build: T-20 mock pictures at 390 and 1440 for all 7 season screens beside the app (web/test-results/leaderboard/pair-*.png); fixed drift: matches and playerMatches rows show the day only (mock), matches rows drop the chevron (mock), playerMatches header line reads "<player> · season".
- 2026-12-01 build: deferred to a later spec: phone bottom tab bar (Room, Auction, Squad, Standings, Matches) drawn in Room mock but built by no spec; on phone Standings and Matches are reachable only by link until it lands. Desktop rail is fine.
- 2026-12-01 build: T-20 done; 22/22 tasks ticked; web lint, tests and e2e leaderboard (6) green.
- 2026-12-01 build: 22/22 tasks done; phone bottom tab bar gap deferred to a later spec by Shanerex; phase verify.
- 2026-12-01 verify: rx:qa pass (AC-1..AC-18), rx:security pass (no findings); merged into review.md.
- 2026-12-01 verify: g3 approved by Shanerex, bump minor; phase close.
- 2026-12-01 close: 3 decisions and 2 learnings written; log collapsed for caps; rx-check done green.
