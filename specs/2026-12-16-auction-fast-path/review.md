---
status: final
---
# Review: 2026-12-16-auction-fast-path

## QA
Ran: `make test` (server verify with Testcontainers, then vitest: 76 files, 945 tests) exit 0; bidding e2e 7/7 against a native server and web.
- AC-1 pass: AuctionNextBidIT (6/6) checks that the answer's nextBid equals the broadcast's and the state's, covers a repeated intent id, and finds no nextBid on a rejection or a pass; Outcome.accepted adds Ladder.next for fresh and replayed bids.
- AC-2 pass: live.test.ts ownBid cases (price, leader, timer and nextBid patched with no refetch; the broadcast replaces the feed copy once; broadcast-first keeps one entry); bidding.spec shows "You're on top" with the STOMP frames held, then one feed row, at 390 and 1440.
- AC-3 pass: live.test.ts stash-and-drain in seq order with no re-read, a refetch drops the stash, an answer for another lot is ignored; auction-view.test holds "Raising paddle…" until lastSeq reaches awaitSeq and covers the 2 s resync; useBid.test awaitSeq cases.
- AC-4 pass: all unit and IT suites green; commit fd6515c changes only bidding.spec.ts among the e2e specs (the upcoming.spec.ts line in the diff against local main comes from b280b17, the deploy PR); pwa-offline.spec.ts untouched and not run (needs a production build); other e2e specs not re-run.
- AC-5 pass: state.md logs before (median 586, p90 619 ms) and after (median 526.5, p90 548 ms), 20 bids each, owner's connection, entry regions bom1 and fra; the decision record repeats them. Prod not re-measured.
- T-1..T-6 pass: each ticked and backed by the evidence above; generated.ts has `nextBid?: number` on the answer type.
- Note (non-blocking): the median gain is 59.5 ms, inside the 0-250 ms estimate, but 526.5 ms is still above NFR-2's ~500 ms; the decision record leaves the rest to a later speed spec or a route change.

## Security
Not run, quick lane.

## Verdict
pass. Blocking: none.
