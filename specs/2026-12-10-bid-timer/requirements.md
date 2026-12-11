---
status: final
---
# Requirements: 2026-12-10-bid-timer

## Problem
Rooms want a faster or slower auction than the fixed clock. openSeconds/bidSeconds exist in room config but no UI sets them and they freeze at go-live.
The Commissioner needs one lot timer, editable before and during the auction; every manager must see it (FR-43).

## Requirements
- R-1: One lot timer per room, whole seconds 5-30, default 10; it replaces separate opening and bid values: it is the opening clock and the reset after every bid.
- R-2: Gap between lots, RTM step timers and any accelerated-round nomination timer are unchanged; the lot timer covers lots only.
- R-3: Before go-live the Commissioner sets it in Room settings, Squad rules; every manager sees the value in force.
- R-4: After go-live only the Commissioner changes it, from the Controls sheet, in the states the matrix allows; the client sends the value as an intent and the server validates role, integer and range.
- R-5: A change applies from the next lot to open; the open lot (also while paused or in an RTM hold) keeps the value it opened with.
- R-6: Each in-auction change is persisted to the append-only event log (value, previous value, actor, time) before it is broadcast, and shows in the audit log. A pre-go-live change is a plain settings save; the go-live event records the value in force.
- R-7: Every manager is told of an in-auction change; a client that connects later reads the value in force and the next-lot value from state, not from replayed notices.
- R-8: Restart rebuilds the timer in force from the log; a resumed lot uses the value it opened with.
- R-9: Changes are applied in server arrival order, last wins; setting the value already in force is a no-op with no event.
- R-10: Existing rooms map stored openSeconds/bidSeconds to one value in 5-30 so none is blocked from going live; the plan decides the mapping and whether old API fields stay.
- R-11: The advisor never pauses or alters the timer (FR-43, FR-123); core code names no sport, role or currency.
- R-12: FR-43 in docs/PaddleUp_PRD.md is reworded: T_open and T_bid become one lot timer, 5-30s, default 10s, Commissioner-editable during the auction, effective next lot.

## State x entry-point matrix
Room settings is editable only before go-live. "Next lot" per R-5.
| State | Room settings | Controls sheet | Restart |
|---|---|---|---|
| lobby (pre-live) | edit, first lot uses it; no audit entry or notice | not available | read from room config; go-live event records it |
| live open lot | read-only | edit; open lot keeps clock | rebuilt; lot resumes with its opening value |
| between lots | read-only | edit; the lot about to open uses it | rebuilt; next lot uses latest value |
| paused | read-only | edit; resume keeps remaining clock | rebuilt; stays paused |
| RTM hold | read-only | edit; hold timers unchanged | rebuilt; hold resumes |
| adjourned | read-only | edit; first lot after resume uses it | rebuilt; stays adjourned |
| resume lobby | read-only | edit; first lot after resume uses it | rebuilt |
| accelerated round | read-only | edit; next lot in round uses it; nomination timer unchanged | rebuilt |
| ended | read-only | refused | rebuilt; value shown, no change |

## Acceptance criteria
- AC-1: A new room shows lot timer 10 and its first lot opens with a 10s clock and resets to 10s after a bid.
- AC-2: 5 and 30 are accepted from Room settings (pre-live) and the Controls sheet (live); 4, 31, 0, -1, 12.5 and non-numbers are refused by the server with a validation error, value unchanged, no event.
- AC-3: A non-Commissioner request from either entry point is refused (403), value unchanged, no event.
- AC-4: With a lot open, 10 to 20: that lot's opening deadline and bid resets stay 10s; the next lot opens with 20s and resets to 20s.
- AC-5: A change between lots, or in an accelerated round, applies to the next lot to open, for both opening clock and reset.
- AC-6: A change while paused or in an RTM hold leaves the remaining lot clock and hold timers unchanged on resume; the next lot uses the new value.
- AC-7: Gap-between-lots, RTM step and accelerated-round nomination durations are identical before and after a change.
- AC-8: The change event is read back from the persisted log at the time of first broadcast (test hook); the audit log lists it for every manager.
- AC-9: All connected managers get the timerChanged notice with the new value; a new tab opened afterwards shows the value in force and the next-lot value with no notice.
- AC-10: Restart after a change during an open lot: the lot resumes with its opening value, the next lot uses the new value; restart with no change keeps the value.
- AC-11: Two simultaneous changes are both logged in arrival order and the later one stands; a request equal to the value in force writes no event.
- AC-12: A room stored with openSeconds 30/bidSeconds 15, and one with out-of-range values, each load with one value in 5-30 and can go live.
- AC-13: Parametrised per matrix row: Room settings edit refused after go-live; Controls change accepted in every state but ended, refused when ended; in adjourned and resume lobby the first lot after resume uses it.
- AC-14: Requesting an advisor lifeline during a lot does not move the lot deadline; no advisor payload contains timer data.
- AC-15: The agnostic acceptance test with the stub pack passes with no core change.
- AC-16: docs/PaddleUp_PRD.md FR-43 states one lot timer 5-30s default 10s, and "T_open" and "T_bid" appear nowhere in it.
- AC-17: Lot timer row and sheet offer only 5-30 in steps of 1 and match design refs 8r, 3ah, 3ai (Home settings:squad, Auction A timer, timerChanged) at 390 and 1440.
- AC-18: A pre-go-live Room settings change writes no audit entry and sends no notice; the go-live event holds the value in force.

## Out of scope
- Separate opening and bid timers; changing gap-between-lots or RTM step timers.
- Per-set or per-lot timers, scheduled timer changes, any advisor behaviour change.
