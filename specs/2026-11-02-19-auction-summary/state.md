---
feature: 2026-11-02-19-auction-summary
phase: build
status: draft
g1: none
g2: approved:Shanerex:2026-12-04
g3: none
bump: none
next: verify phase: /code-review on the branch, then close
---
# State: 2026-11-02-19-auction-summary

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-11-02 intake: feature created, pre-seeded from docs/PaddleUp_PRD.md; build order in docs/roadmap.md
- 2026-11-02 intake: scope: FR-52; module: auction, rooms
- 2026-11-02 intake: depends on: 2026-11-02-09-auction-controls, 2026-11-02-10-squads
- 2026-11-02 intake: why: auction close needs a validation report, and the Report Card hangs off it.
- 2026-11-02 intake: who: Commissioner (resolves flags); all Managers.
- 2026-11-02 intake: done-when: at close a summary shows every squad, spend and purse left, and flags any franchise below the squad or a role minimum for Commissioner resolution.
- 2026-11-17 intake: design refs drawn (P-1, approved 2026-11-17 by Shanerex): App Screens 9k-9n (Room `summary`, `summaryResolve`, `summaryManager`, `summaryClear`). Open: 19 ships before 25-report-card, so the Report Card link on the summary needs hiding until 25.
- 2026-12-04 plan: quick.md drafted (6 ACs, 6 tasks); awaiting g2
- 2026-12-04 plan: g2 approved by Shanerex; phase build
- 2026-12-04 build: T-1..T-3 done (summary endpoint, flag_assigned and flag_waived events, audit); server tests green
- 2026-12-04 build: T-4, T-5 done (EndedSummary and Resolve sheet in the Auction route; ClosedCard removed); vitest green
- 2026-12-04 build: T-6 done (e2e/summary.spec.ts, 2 passed on alt ports; 390 and 1440 pairs beside 9k, 9l, 9m, 9n); all tasks ticked
- 2026-12-04 build: deferred to design: waive-selected reason field (not drawn in 9l; reuses re-open reason input) and the phone bottom tab bar (not in RoomFrame)
