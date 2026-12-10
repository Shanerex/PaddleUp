---
status: final
---
# Quick: 2026-12-10-upcoming-lots

## Change
Managers decide "go for this lot or wait" by knowing who is still to come. An "Up next" chip on the
auction screen opens a read-only sheet: the rest of the current set, then the whole next set, in play
order. The server builds the list from its live queue and sends it with the auction state; FR-123 is
unchanged, so the list never reaches the advisor. Main round only. Design refs: Auction A Spotlight
chip row (Up next) and scenes `upcoming`, `upcomingLast` (Explorations 3aj, 3ak, approved 2026-12-10).

## Acceptance criteria
- AC-1: The auction state (REST snapshot, and what a client holds after each lot opens, closes, is skipped or re-opened) carries the upcoming lots: the queue in play order, cut after the last lot of the set that follows the current one, each with lot number, role, name, tags, set and base price. A re-opened lot sits first. In the last set it holds only the rest of that set and says it is the last set. It is empty in the accelerated round and outside a live main round. The server builds it from the queue; the client never derives it.
- AC-2: Mid-set, at a set boundary, in the last set, after a skip and after a re-open, the list matches the server's queue (server tests per case); a restart rebuilds the same list from the log.
- AC-3: Every room member, Commissioner observer included, sees an "Up next" chip in the auction chip row during the main round; it is hidden in the accelerated round. It opens the sheet titled "Up next · N lots", grouped as mock 3aj (set title, "Rest of this set" / "Next set" note, rows with DM Mono lot number, role badge, name, tags, BASE in DM Mono), with the last-set note of mock 3ak and the play-order footnote; no actions. Checked beside the mocks at 390 and 1440.
- AC-4: The sheet updates live when the lot changes with the sheet open, and a new tab or reconnect shows the same list as an open tab.
- AC-5: No advisor code path reads the upcoming list: a test fails if any class in the advisor module references it. Role, tag and currency text come from the room's pack; `scripts/check-agnostic.sh` passes and the stub pack test passes with no core change.

## Tasks
- [x] T-1 (AC-1, AC-2): Upcoming-lots builder in the auction service from the state queue (current set rest, next set, re-open first, last-set flag, empty outside the main round); unit tests for mid-set, set boundary, last set, skip, re-open and accelerated round.
- [x] T-2 (AC-1, AC-2, AC-4): `AuctionStateDto` gains the upcoming list and last-set flag via `AuctionViews`; make sure clients get it after each lot change (snapshot or broadcast, whichever the state already uses for `nextLot`); restart-from-log test.
- [ ] T-3 (AC-5): Advisor boundary test that no advisor-module class references the upcoming list or its dto; agnostic check.
- [ ] T-4 (AC-3, AC-4): Regenerate `web/src/api/generated.ts`; Up next chip and read-only sheet per mocks 3aj/3ak, pack labels and currency formatting; component tests for two groups, last set, re-open first, empty, hidden in accelerated round, observer.
- [ ] T-5 (AC-3, AC-4): Playwright: open the sheet mid-set, advance a lot with it open, new tab shows the same list; screenshots at 390 and 1440 beside 3aj and 3ak.
