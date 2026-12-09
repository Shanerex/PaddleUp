---
status: draft
---
# Quick: 2026-11-02-16-agnostic-acceptance

## Change
NFR-12, the P0 exit check: one scripted end-to-end test drives a whole season cycle on the stub
football pack (`server/src/test/resources/packs/stub`) through the public REST API and the auction
runner, with zero core code changes. Today the pieces are covered one by one (AuctionStubPackIT,
ManualStatsStubPackIT, LeaderboardStubPackIT, CoreAgnosticTest); this test joins them into one cycle
and runs inside `make test`. Tests only: no main source, schema or UI change. No Design refs.

## Acceptance criteria
- AC-1: On the stub pack only, a Commissioner creates a room from the pack presets, managers join with the invite code and create franchises, and an app admin imports a season pool validated against the pack's roles and tags.
- AC-2: The auction is scheduled and run to the end: bids, a sold lot, an unsold lot, a refused bid from the eligibility guard, and the summary with every squad legal or resolved; every event is in the audit log.
- AC-3: The Commissioner enters a manual stat sheet for a match using the pack's stat schema; points follow the pack's default rule set, and a repeat recompute gives the same totals.
- AC-4: Standings, the match view and the point breakdown show the expected totals per franchise, drillable to stat-by-stat points.
- AC-5: Role, tag, stat and currency ids asserted in the test come from the loaded pack, not literals in core; `CoreAgnosticTest` and `scripts/check-agnostic.sh` stay green; `git diff main -- server/src/main web/src` is empty.

## Tasks
- [ ] T-1 (AC-1): `AgnosticSeasonCycleIT` on the stub pack dir: room, invites, franchises, pool import.
- [ ] T-2 (AC-2): schedule and drive the auction to `ended` (reuse AuctionStubPackIT helpers), summary and audit-log asserts.
- [ ] T-3 (AC-3, AC-4): manual stat sheet, recompute twice, standings, match view and breakdown asserts.
- [ ] T-4 (AC-5): ids read from the pack in the test; confirm no main-source diff; `make test` and `make lint` green.
