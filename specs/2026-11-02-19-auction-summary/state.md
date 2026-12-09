---
feature: 2026-11-02-19-auction-summary
phase: done
status: approved
g1: none
g2: approved:Shanerex:2026-12-04
g3: none
bump: minor
next: open a PR; a human merges
---
# State: 2026-11-02-19-auction-summary

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-11-02 intake: created from PRD FR-52 (auction, rooms; depends on 09-auction-controls, 10-squads); who: Commissioner resolves flags, all Managers view; done-when: close summary shows squads, spend, purse and flags short squads or role minimums
- 2026-11-17 intake: design refs drawn (P-1, approved 2026-11-17 by Shanerex): App Screens 9k-9n (Room `summary`, `summaryResolve`, `summaryManager`, `summaryClear`). Open: 19 ships before 25-report-card, so the Report Card link on the summary needs hiding until 25.
- 2026-12-04 plan: quick.md drafted (6 ACs, 6 tasks); awaiting g2
- 2026-12-04 plan: g2 approved by Shanerex; phase build
- 2026-12-04 build: T-1..T-3 done (summary endpoint, flag_assigned and flag_waived events, audit); server tests green
- 2026-12-04 build: T-4, T-5 done (EndedSummary and Resolve sheet in the Auction route; ClosedCard removed); vitest green
- 2026-12-04 build: T-6 done (e2e/summary.spec.ts, 2 passed on alt ports; 390 and 1440 pairs beside 9k, 9l, 9m, 9n); all tasks ticked
- 2026-12-04 build: deferred to design: waive-selected reason field (not drawn in 9l; reuses re-open reason input) and the phone bottom tab bar (not in RoomFrame)
- 2026-12-04 build: T-1..T-6 done (59961d7, 66a2226); phase verify
- 2026-12-04 verify: QA pass, no blocking ACs; T-5 design gap open (waive-selected state undrawn)
- 2026-12-04 verify: bump minor; T-5: draw waive-selected state in Room.dc.html for approval
- 2026-12-04 verify: drew summaryWaive (App Screens 9o) in Room.dc.html; awaiting design approval
- 2026-12-04 verify: summaryWaive (App Screens 9o) approved by Shanerex; T-5 design gap closed

- 2026-12-04 close: decision and learning written; rx-check done green; phase done
- 2026-12-06 review: /code-review on PR #24, 3 findings. Fixed: summary fixes (assign and waive) refused 409 season_started once the room is season_live or completed or any match has points, summary carries fixable and the web hides Resolve; waive audit line now reads "waived the minimums". Kept by decision (Shanerex): a role gap only offers that role.
- 2026-12-06 review: deferred to FR-62 trades (P2, no spec yet): a franchise short on both squad and a role with no unsold player of that role can only be waived, and the waiver blocks filling its other open places; a trade window with swap deals covers it.
