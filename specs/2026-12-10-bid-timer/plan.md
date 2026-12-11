---
status: final
---
# Plan: 2026-12-10-bid-timer

## Approach
- One room value `lotSeconds` (5-30, default 10) replaces `openSeconds`/`bidSeconds` in room config (R-1, R-3); `gapSeconds` and the RTM step timers stay as they are (R-2, AC-7).
- After go-live the value lives only in the auction log: `auction_started.lotSeconds` (R-6, AC-18), then a new Commissioner control `lot_timer` that logs `lot_timer_changed {from, to}` through the existing runner path (persist, apply, broadcast, reply), as the other controls do (R-4, R-6, R-9, decision 2026-11-17-controls-as-runner-intents-in-one-log).
- State keeps two numbers: `lotSeconds` (in force, used by the next lot to open) and `openLotSeconds` (copied from `lotSeconds` when a lot opens; used for that lot's bid resets and restart resume). This gives "next lot" semantics in every matrix row with no special cases for pause, RTM hold or adjourn (R-5, R-8, AC-4..AC-6, AC-10).
- Existing rooms (owner Q1 = A): a Flyway data migration maps `lotSeconds = clamp(coalesce(bidSeconds, 10), 5, 30)`, drops the old keys and bumps `config_version`; the old fields leave the API (R-10, AC-12).
- Web: Lot timer row in Room settings (Squad rules), Lot timer row and sheet in the Controls sheet, timerChanged notice for live events only, audit label (AC-9, AC-17).

## Options considered
- Existing rooms (R-10): (A, chosen by owner) Flyway V17 rewrites `rooms.config`, old API fields removed; one shape everywhere, nothing deployed yet. (B) Map on read in `RoomConfigDto`, keep `openSeconds`/`bidSeconds` as deprecated read-only fields; two shapes linger in the API and generated.ts. (C) Use `openSeconds` clamped; changes the feel of every reset.
- Where the timer lives after go-live: (A, chosen) in the log and state only, room config frozen; replay rebuilds it (R-8). (B) Write live changes back to `rooms.config`; two sources of truth, rejected by the controls decision.
- Bid reset source: (A, chosen) `openLotSeconds` in state, set by the reducer at `lot_opened`; no payload change. (B) Add `seconds` to every `lot_opened` payload; more explicit but changes a hot event for no replay gain.

## Design
Rooms (`server/.../rooms`):
- `db/migration/V17__lot_timer.sql`: per room, set `config.lotSeconds` as above, remove `openSeconds`/`bidSeconds`, bump `config_version` so a stale settings tab gets 409 `stale_version` instead of saving the default.
- `dto/RoomConfigDto`: `Integer lotSeconds` (absent reads as `DEFAULT_LOT_SECONDS = 10`, schema doc "5 to 30"); remove `openSeconds`, `bidSeconds`, their defaults; `withName`/`withScoringRules` updated.
- `service/RoomConfigValidator`: `LOT_SECONDS_MIN = 5`, `LOT_SECONDS_MAX = 30`, `timer("lotSeconds", ...)`; drop OPEN/BID constants.
- `service/RoomService.saveConfig` unchanged: already 403 for non-Commissioner and 409 `room_locked` after go-live (AC-3, AC-13); a pre-live save writes no auction event (AC-18).
- Strict integers (AC-2, owner Q2 = A): `com.paddleup.config.JsonLimitsConfig` turns off float-to-int and string-to-int coercion app-wide, so `12.5` and `"12"` give 400 instead of 12; the full server suite is run to catch regressions.

Auction (`server/.../auction`):
- `model/AuctionState`: replace `openSeconds`, `bidSeconds` with `lotSeconds`, `openLotSeconds` (record, Builder, `initial`).
- `model/EventKind.LOT_TIMER_CHANGED`; `model/Events.lotTimerChanged(seq, at, actor, intentId, from, to)`; `Events.auctionStarted` writes `lotSeconds` (no open/bid keys). No schema change: `auction_events.kind` is free text.
- `service/AuctionReducer`: `started` reads `lotSeconds`, falling back to `clamp(bidSeconds, 5, 30)` for a log written before this spec; `LOT_OPENED` sets `openLotSeconds = lotSeconds`; `LOT_TIMER_CHANGED` sets `lotSeconds = to`.
- `service/TimerRules` (lot open: `lotSeconds`; `resume`: `openLotSeconds`), `IntentRules` (bid reset: `openLotSeconds`), `ControlRules.endRound` (first accelerated lot: `lotSeconds`), `AuctionRunner.goLive` (`config.lotSeconds()` for event and lot 1).
- `model/Control`: `Action.LOT_TIMER`, new `int seconds`. `dto/ControlRequest`: `Integer seconds` (required for `lot_timer`).
- `service/AuctionService.control`: role check first (403), then for `lot_timer` missing or out-of-range `seconds` is 400 `AuctionRequestException("seconds", ...)` before the runner: no event, no rejection row (AC-2, AC-3).
- `service/ControlRules.lotTimer`: LIVE, PAUSED, ADJOURNED, RESUME_LOBBY, MAIN_DONE, NOMINATING accepted; NONE, SCHEDULED, ENDED rejected `wrong_phase` (lobby uses Room settings; AC-13). `seconds == lotSeconds` rejected `unchanged` (new `Reason.UNCHANGED`), stored in `auction_rejections` under the intent id like other refusals, no event (owner Q3 = A). Arrival order is queue order (AC-11).
- Adjourn with a lot held: that lot resumes on its `openLotSeconds` (R-5); "first lot after resume" in the matrix is the first lot opened after it (owner-accepted reading).
- `service/AuditViews`: `LOT_TIMER_CHANGED` in ADMIN, detail `from`, `to` (AC-8).
- `dto/AuctionConfigDto`: `lotSeconds` (in force, next lot), `openLotSeconds` (open or last lot), `gapSeconds`, `ladder`, `Integer nextLotNo` (queue head, for "Starts with Lot N"; null when none). `openSeconds`/`bidSeconds` removed. Only the `config` block of `AuctionViews.state` changes; `AuctionStateDto` is untouched (upcoming-lots overlap).
- Advisor: no change (R-11). A reducer test proves `lifeline_spent` leaves `deadline` and timers unchanged; a source scan proves `advisor` reads no auction timer field (AC-14).

Web (`web/src`):
- `api/generated.ts` regenerated (`npm run gen:api`) after the server DTOs land.
- `auction/view.ts`: clock total and "resets to Ns" from `config.openLotSeconds`; `auction/lobby.tsx` TIMER rule shows the one lot timer.
- `app/rooms/[roomId]/room-view.tsx`: Squad rules Lot timer row, stepper 5-30 step 1; editable by the Commissioner pre-live, read-only for managers and after go-live. Design refs: Home.dc.html settings:squad (App Screens 8r).
- `app/rooms/[roomId]/auction/controls.tsx`: Lot timer row and sheet (stepper, "Now Ns", "Starts with Lot N", "Lot M keeps its Ns clock", "Set to N" disabled when equal to the value in force). Design refs: Auction A Spotlight.dc.html sheet `timer`; Auction Explorations.dc.html 3ah.
- `auction/live.ts`: `lot_timer_changed` raises an `adminEvent` only when `seq > state.lastSeq` (live, never on replay) and triggers the state refetch; `notices.tsx` timerChanged notice. Design refs: Auction Explorations.dc.html 3ai.
- `auction/audit.ts`: label for `lot_timer_changed` ("Lot timer 10s to 20s").

Docs: `docs/PaddleUp_PRD.md` FR-43 (R-12, AC-16); decision record `docs/knowledge/decisions/2026-12-10-one-lot-timer-next-lot.md`.

## Architecture changes
Patch for docs/knowledge/architecture.md (human approves; not a task):
- Rooms, replace "Config carries `openSeconds`, `bidSeconds` and `gapSeconds` (never null on read: absent means 20, 10 and 5 s; ranges 5-120, 3-60, 0-30)." with "Config carries `lotSeconds` and `gapSeconds` (never null on read: absent means 10 and 5 s; ranges 5-30 and 0-30). `lotSeconds` is the opening clock and the reset after every bid; after go-live it changes only through the auction log."
- Auction engine, add: "The lot timer in force comes from `auction_started.lotSeconds` and later `lot_timer_changed` events; a lot keeps the value in force when it opened (bid resets and restart resume included), so a change takes effect from the next lot."
- Shared infrastructure, extend the `JsonLimitsConfig` line: "and refuses float or string values for integer fields (400)."

## Risks
- Parallel spec 2026-12-10-upcoming-lots edits `AuctionViews`, `AuctionStateDto`, `generated.ts`: keep this change to `AuctionConfigDto` and the `config` block; regenerate `generated.ts` last, after rebasing on whichever merges first.
- App-wide strict integers may refuse a float or numeric string some client sends today: T-27 runs the full server suite and the web tests; any break is fixed at the sender, not by loosening the mapper.
- An auction in flight on a pre-spec log: reducer fallback keeps it replayable; its open lot resets on the clamped old `bidSeconds`.
- Stale settings tab after deploy posting old fields: the migration's version bump turns it into 409, never a silent reset to 10.
- `unchanged` stored as a refusal under the intent id: a resend gets the same answer; the sheet disables "Set" when equal so users rarely see it.
