---
status: final
---
# Tasks: 2026-12-10-bid-timer

## Tasks
<!-- Each task cites at least one existing AC. Tick to - [x] when done. -->
Rooms
- [x] T-1 (AC-12): `V17__lot_timer.sql` maps each room's config to `lotSeconds = clamp(coalesce(bidSeconds,10),5,30)`, drops `openSeconds`/`bidSeconds`, bumps `config_version`; Testcontainers test with rooms stored at 30/15, 3/60, 200/1 and with no timer keys.
- [x] T-2 (AC-1, AC-2): `RoomConfigDto.lotSeconds` (absent reads 10) replaces `openSeconds`/`bidSeconds`; `RoomConfigValidator` checks 5-30; tests: new room reads 10, 5 and 30 saved, 4, 31, 0, -1 refused with a `lotSeconds` violation and the stored value unchanged.
- [x] T-3 (AC-2): `JsonLimitsConfig` refuses float and string values for integer fields app-wide; tests: config save with 12.5, "12", "abc" gives 400 and leaves the config unchanged; control `lot_timer` with 12.5 gives 400.
- [x] T-4 (AC-3, AC-13, AC-18): Room settings tests: a manager's save is 403; a save after go-live is 409 `room_locked`; a pre-live save writes no auction event, no audit row and no broadcast.
- [x] T-5 (AC-12): go-live test: rooms migrated from 30/15 and from out-of-range values go live and lot 1 opens with the mapped value.
Auction engine
- [x] T-6 (AC-1, AC-18): `AuctionState` gets `lotSeconds` and `openLotSeconds` in place of open/bid; `Events.auctionStarted` writes `lotSeconds`; `AuctionRunner` go-live uses `config.lotSeconds()`; reducer `started` reads it (fallback `clamp(bidSeconds,5,30)` for an old log) and `LOT_OPENED` copies it to `openLotSeconds`; reducer tests incl. an old-log replay.
- [x] T-7 (AC-1, AC-4): `TimerRules` opens lots on `lotSeconds` and resumes on `openLotSeconds`, `IntentRules` resets bids to `openLotSeconds`, `ControlRules.endRound` opens on `lotSeconds`; pure tests: 10s opening deadline, 10s reset after a bid.
- [x] T-8 (AC-4, AC-11, AC-13): `EventKind.LOT_TIMER_CHANGED`, `Events.lotTimerChanged(from,to)`, `Control.Action.LOT_TIMER` + `seconds`, `ControlRules.lotTimer`, `Reason.UNCHANGED`, reducer applies `to`; pure tests parametrised over every matrix row (accepted in all but lobby and ended; ended refused; equal value refused `unchanged` with no event).
- [x] T-9 (AC-2, AC-3): `ControlRequest.seconds`; `AuctionService.control` refuses a manager with 403 first, then missing or out-of-range seconds (4, 31, 0, -1) with 400 before the runner; integration tests: no event and no rejection row; 5 and 30 accepted live.
- [x] T-10 (AC-4, AC-5): runner tests on a stepped Clock: 10 to 20 with a lot open keeps that lot's opening deadline and resets at 10s, next lot opens and resets at 20s; a change between lots and in an accelerated round applies to the next lot.
- [x] T-11 (AC-6, AC-7): runner tests: a change while paused and during an RTM hold leaves the remaining lot clock and hold deadlines unchanged on resume, next lot uses the new value; gap, RTM step and nomination durations equal before and after.
- [x] T-12 (AC-13): runner tests: change while adjourned and in the resume lobby; a lot held by the adjourn resumes on its opening value, the first lot opened after resume uses the new value.
- [x] T-13 (AC-8): broadcast test hook reads `lot_timer_changed` back from `auction_events` at first broadcast; `AuditViews` lists it under admin with `from`/`to` for a manager.
- [x] T-14 (AC-9): `AuctionConfigDto` carries `lotSeconds`, `openLotSeconds`, `nextLotNo` (open/bid removed) from `AuctionViews`; test: state read after a change shows the value in force and the open lot's value.
- [x] T-15 (AC-10): restart tests: change during an open lot then restart (deadline passed while down) resumes with the opening value and the next lot uses the new value; restart with no change keeps the value.
- [x] T-16 (AC-11): two concurrent `lot_timer` controls are logged in arrival order and the later value stands; a request equal to the value in force writes no event, stores `unchanged` under its intent id, and a resend gets the same answer.
- [x] T-17 (AC-14): reducer test: `lifeline_spent` during a lot leaves `deadline`, `lotSeconds`, `openLotSeconds` unchanged; source-scan test: the `advisor` package reads no auction timer field or `AuctionConfigDto`.
- [x] T-18 (AC-15): the agnostic acceptance test with the stub pack and `scripts/check-agnostic.sh` pass with no core change; update only test fixtures that named the old timer fields.
Web
- [x] T-19 (AC-9): regenerate `web/src/api/generated.ts` (`npm run gen:api`) after T-2, T-9, T-14; fix type errors and fixtures that used `openSeconds`/`bidSeconds`.
- [x] T-20 (AC-1): `auction/view.ts` clock total and "resets to Ns" from `config.openLotSeconds`; `auction/lobby.tsx` TIMER rule shows the one lot timer; Vitest. Design refs: Auction A Spotlight.dc.html (timer).
- [x] T-21 (AC-17, AC-3): `room-view.tsx` Squad rules Lot timer row, stepper 5-30 step 1, editable by the Commissioner pre-live, read-only for managers and after go-live; Vitest for bounds and roles. Design refs: Home.dc.html settings:squad Lot timer row (App Screens 8r).
- [x] T-22 (AC-17, AC-2): `controls.tsx` Lot timer row and sheet (stepper 5-30, "Now", "Starts with Lot N" from `nextLotNo`, "Set to N" disabled when equal to the value in force) sending control `lot_timer`; Vitest. Design refs: Auction A Spotlight.dc.html sheet `timer`, Auction Explorations.dc.html 3ah.
- [x] T-23 (AC-9): `live.ts` raises an `adminEvent` for `lot_timer_changed` only when `seq > lastSeq` and refetches state; `notices.tsx` timerChanged notice; Vitest: live event shows it, replay or fresh load does not. Design refs: Auction Explorations.dc.html 3ai.
- [x] T-24 (AC-8): `auction/audit.ts` label for `lot_timer_changed` with from and to; Vitest.
Docs
- [x] T-25 (AC-16): reword FR-43 in `docs/PaddleUp_PRD.md` (one lot timer, 5-30s, default 10s, Commissioner-editable live, effective next lot); "T_open" and "T_bid" gone from the file.
- [x] T-26 (AC-4, AC-12): decision record `docs/knowledge/decisions/2026-12-10-one-lot-timer-next-lot.md` (log-only timer after go-live, openLotSeconds, mapping of old rooms, app-wide strict integers, rejected options).

Regression
- [x] T-27 (AC-2, AC-15): after T-3, run the full server suite (`./mvnw -q verify`) and the web tests; fix any sender that relied on float or string coercion to integers at the sender, never by loosening the mapper.
