---
status: final
---
# Review: 2026-12-10-upcoming-lots

## QA
Round 3 at db3172b: make test exit 0 (server 1535 tests, web 76 files / 900 tests), make lint exit 0, check-agnostic ok. web/e2e/upcoming.spec.ts last run green after fix loop 1 (a607ba0) on alt ports; not re-run after F-7 (labels only, no layout change).
- AC-1 pass: UpcomingLots builds the list from the queue (no, role, name, tags, set, basePrice, reopened); cut after the next set; empty outside a live main round and in the accelerated round.
- AC-2 pass: UpcomingLotsTest 27 cases (mid-set, boundary, last set, skip, re-opens incl. open re-open); AuctionUpcomingIT 7; AuctionRecoveryIT rebuilds after restart.
- AC-3 pass: chip and sheet per 3aj/3ak, observer sees it, hidden in accelerated round; 390/1440 pairs checked. Re-opened group note "Re-opened, back next" approved by the owner as built (mock scene to be added on a design branch).
- AC-4 pass: sheet follows the server while open; e2e covers skip with sheet open, offline tab catching up, new tab.
- AC-5 pass: AdvisorBoundaryTest is an ArchUnit rule (no advisor class may depend on AuctionStateDto, UpcomingLotDto or AuctionService#state), proven on leaky fixtures; check-agnostic ok.
- Code review (/code-review, medium): F-1 re-open from an earlier set collapsed the list; F-2 labels before lot 1; F-3 duplicate group key; F-4 weak boundary test; F-5 lastSet in the gap; F-6 seed-dependent e2e; F-7 (QA) open re-opened lot. All resolved in fix loops 1 and 2.
- Residual, non-blocking: server and web re-open rules are separate code with no shared-fixture test (deferred, see state.md).

## Security
Not run, quick lane.

## Verdict
pass. No blocking items.
