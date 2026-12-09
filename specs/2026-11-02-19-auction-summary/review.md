---
status: final
---
# Review: 2026-11-02-19-auction-summary

## QA
Ran `make test` (exit 0: server verify incl. Testcontainers ITs; web vitest 61 files, 697 tests) and `make lint` (exit 0, check-agnostic ok). Reports: AuctionSummaryIT 7/7, SummaryRulesTest 9/9, AuctionStubPackIT 7/7, AuctionRecoveryIT 13/13.

- AC-1 pass: AuctionSummaryIT 409 `not_ended` before end, 404 non-member, per-franchise squad/spent/purse/squadShort/roles after; summary.totals in SummaryViews. SummaryRulesTest flags squad and role minimums.
- AC-2 pass: web/e2e/summary.spec.ts + summary.test.tsx cover 9k (Resolve), 9m (none), 9n (clear), row opens squad; 390/1440 pair PNGs exist in web/test-results/summary (I viewed 390 resolve: matches 9l; mock pill says SEASON LIVE vs ours AUCTION LIVE, pre-existing frame, not this spec).
- AC-3 pass: SummaryRulesTest blocks purse, squad max, quota (shown, blocked even if client sends); IT assign at base cuts purse 1000 to 980, flag clears once met.
- AC-4 pass: IT blank -> reason_required, 141 chars -> reason_too_long, `<i>` stripped, flag `waived`, openFlags unchanged count excludes it.
- AC-5 pass: IT 403 manager / 404 outsider / 409 before ended, seq unchanged; repeated intent answers same seq, fresh stale intent -> not_unsold / not_flagged, one event; audit lists flag_assigned (amount) and flag_waived (reason), no actor; AuctionRecoveryIT replays both after restart. Log-before-broadcast is via the shared decideAndCommit path (read, not separately tested).
- AC-6 pass: AuctionStubPackIT summary/assign/waive on stub pack; scripts/check-agnostic.sh ok; SummaryRules reads roles from SquadRules only.
- T-1..T-6 pass: all ticked and backed by the tests above.
- T-5 non-blocking: waive-selected state (inline Reason textarea, selected-group border) is not drawn in Room.dc.html summaryResolve (9l shows Waive unselected only). Dev reused the drawn "Reason (every manager sees it)" input from Auction A Spotlight. CLAUDE.md says no screen -> draw in source and get approval first, never invent layout in code. Strictly a breach (the composition inside the sheet is new); mitigated: component and copy are reused, 9l otherwise matches. Not an AC failure; needs the waive-selected state drawn in Room.dc.html and approved, or explicit approval of the reuse.
- T-4 non-blocking: phone bottom tab bar absent from RoomFrame (state.md "deferred to design"); outside this spec's ACs. Deferral lines say "deferred to design", not "deferred to <id>" as CLAUDE.md asks.

## Security
Not run, quick lane.

## Verdict
pass. Blocking: none. Open before close: T-5 waive-selected state needs drawing in Room.dc.html and approval (or explicit approval of the reuse).
