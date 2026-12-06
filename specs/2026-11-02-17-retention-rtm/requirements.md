---
status: final
---
# Requirements: 2026-11-02-17-retention-rtm

## Problem
Rooms mirroring real teams or starting a later season cannot keep a core squad before the auction or reclaim a player at the hammer (FR-30, FR-31, FR-32, FR-49); managers also join and leave between seasons, so retention and RTM cannot always apply.
Commissioner assigns previous squads, picks Fresh or Continue, and sets costs; Managers retain and use RTM cards.
Design refs: Room `retention`, `sheetSchedule`, `lobbyReschedule` (Room.dc.html); AuctionRtm.dc.html; Auction A Spotlight RTM steps (rtmStep, rtmRaise, rtmDecline); audit RTM filter (09). Other states are a design gap (Dependencies).

## State x entry-point matrix: retention window
Lifetime: one room season. "reject" returns a reason and writes nothing. R = retentions per franchise; tags, limits and costs come from the Sport Pack and room config. "Fresh / unscheduled" covers a room not yet scheduled and a Fresh schedule.
| entry point | Fresh / unscheduled | open | closed |
|---|---|---|---|
| Commissioner assigns or edits previous squads (current franchises only) | allowed until a schedule is submitted (R-1) | reject | reject |
| Commissioner sets mode, R, tag limits, costs | allowed until a schedule is submitted (R-2) | reject | reject |
| Commissioner submits schedule (Fresh / Continue) | Fresh: schedules, no window; Continue: opens window with the schedule if R-16 holds, else refused (R-16) | reject (mode is fixed, R-5) | per 06, Fresh/Continue not re-chosen |
| Commissioner reschedules start (`lobbyReschedule`) | per 06 | allowed only if the new start is after the close (R-5) | per 06 |
| Manager selects, deselects or re-saves ("Lock in") picks | reject | saved, still editable, if the franchise has a previous squad and the picks are within R and tag limits (R-3) | reject |
| Close instant reached, or Commissioner closes early | n/a | selections applied, window closed; pool below minimum warns the Commissioner (R-5, R-17) | n/a |
| Restart, new tab | state kept | rebuilt, same close instant (R-6) | cards, purses, squads and any pool warning kept |

## State x entry-point matrix: RTM offer
Lifetime: one lot at the hammer. Three timers T_invoke, T_raise, T_match are room config (R-8); no pack default. Timers freeze while paused (09 R-4). "None" covers Fresh rooms, new franchises, departed managers' players and franchises without an eligible card.
| entry point | none (no eligible card) | offered | invoked, raise pending | raised, match pending | settled |
|---|---|---|---|---|---|
| Lot closes with a winner | sold as normal (06 R-8) | n/a | n/a | n/a | n/a |
| Lot closes, previous franchise eligible | offered (R-8) | n/a | n/a | n/a | n/a |
| RTM franchise invokes or passes | reject | invoke goes on; pass sells to winner (R-9) | reject | reject | reject |
| Winner raises or holds | reject | reject | raise sets the new price, hold keeps it; one decision (R-10) | reject | reject |
| RTM franchise matches or declines | reject | reject | reject | match: player to RTM franchise; decline: player to winner (R-11) | reject |
| Timer expires | n/a | T_invoke: counts as pass | T_raise: counts as hold | T_match: counts as decline | n/a |
| Other bid, pass, Commissioner skip or re-open | per 06, 09 | reject | reject | reject | skip per 09; re-open of an RTM-matched lot restores card and purses (R-15) |
| Pause, restart, new tab | per 09 | resumes with remaining time from the log (R-13) | same | same | final state shown |

## Requirements
- R-1: Previous squads are assigned by the Commissioner by hand, to current franchises only, before scheduling (FR-30 mirror mode); a franchise without one is "new" this season, and players of departed managers stay in the pool with no RTM; the Sport Pack preset picks the default mode (R-16), not an on/off flag.
- R-2: Cost mode is slab or custom (FR-31): slab costs come from the pack, per pick order and tag; custom costs are set by the Commissioner per player; R and per-tag limits default from the pack and are editable until a schedule is submitted.
- R-3: In Continue, a manager with a previous squad may retain only own previous-squad players, up to R, within the per-tag limits (FR-30); "Lock in" saves the picks but they stay editable until the window closes; the page shows used and remaining per tag, purse after retention and RTM cards, all computed by the server; a new franchise has no picks to make.
- R-4: The cost of each retention is the slab or custom cost, deducted from that franchise purse at window close (FR-31); the Commissioner sees every franchise selection.
- R-5: The window opens when a Continue schedule is submitted (no separate open action) and closes at the Commissioner-set UTC close, or early by the Commissioner; at close all saved selections are applied: purses debited, players added to squads, players removed from the auction pool. While it is open, a reschedule cannot move the start to or before the close, and the mode cannot change.
- R-6: The schedule submit (mode, close, start) and any early close are one persisted, audited action each, committed before reply and shown as admin entries in the audit log (09 R-11); every Commissioner retention action is audited likewise; retention state survives restart.
- R-7: RTM cards = R minus retentions used, only for franchises with a previous squad; new franchises have 0 cards (a deliberate reading of FR-32); a franchise may RTM a player only if it holds a card and its retentions in that player's tag are below that tag's limit (FR-32).
- R-8: At the hammer on a won lot, if the player's previous franchise is eligible (R-7), has purse for the winning price, and passes the FR-44 guard (08), the server pauses the lot and offers RTM; otherwise the lot sells as normal. Room config holds three timers: T_invoke (default 30 s, FR-49), T_raise (default 20 s), T_match (default 30 s), each bounded 5 to 120 s and validated on write; no core constant.
- R-9: Invoke or pass is one decision by the RTM franchise within T_invoke; a pass or timeout sells to the winner at the winning price.
- R-10: After an invoke the winner has one final decision within T_raise: hold, or raise to any amount at or above the next increment (FR-42), subject to purse and the FR-44 guard; timeout means hold.
- R-11: The RTM franchise then matches the standing amount or declines within T_match; timeout means decline. Match gives the player to the RTM franchise, debits the standing amount, consumes one card; decline gives the player to the winner at the standing amount and the card is kept (FR-49).
- R-12: Every RTM step (offered, invoked, passed, raised, held, matched, declined, timeout) is a logged auction event with franchise, lot and amount, persisted before broadcast and filed under the audit RTM kind (09 R-11); bids and decisions are irrevocable and carry intent ids (06 R-10).
- R-13: RTM state, remaining time, and standing amount are rebuilt from the log on restart and sent in full state to a new tab (06 R-13, R-14); the server alone decides, and the advisor never pauses or extends any RTM timer.
- R-14: No core code, schema or string names a sport, tag or currency; tags, limits, slabs and currency come from the room's Sport Pack, and the stub football pack runs retention and RTM with zero core changes.
- R-15: Re-opening (09 R-6) a lot settled by an RTM match restores the RTM card to the RTM franchise, refunds its matched amount, and leaves the winner purse as before the lot; the reversal is a logged, audited event, and the lot restarts from base price with RTM offered again at its next hammer.
- R-16: The schedule sheet (Room `sheetSchedule`) offers "Fresh auction" or "Continue with previous squads", preselected by the pack preset. Fresh: no window, no RTM cards, previous-squad assignments ignored, all players in the pool. Continue: refused with a reason unless at least one current franchise has a previous squad; it also takes a UTC retention close that must be before the auction start, else rejected. Submit schedules the auction and, for Continue, opens the window in one action (R-5, R-6).
- R-17: At window close (R-5), if the remaining auction pool is below the 06 pool minimum (05 R-15), the Commissioner is warned at once: a warning on the room screen and an audit entry; the warning does not block the close, and go-live still refuses as in 06 R-2.

## Acceptance criteria
- AC-1: Previous-squad assignment to a current franchise is accepted before a schedule is submitted and rejected after, and to a non-franchise is rejected; a Fresh submit creates no window and no RTM cards, ignores any assignments and leaves every player in the pool (R-1, R-16).
- AC-2: Slab mode charges the pack slab by pick order and tag; custom mode charges the Commissioner-set per-player cost; edits after a schedule is submitted are rejected (R-2).
- AC-3: A retention of another franchise's player, a pick beyond R, or a pick beyond a tag limit is rejected with a reason; a valid pick shows updated used, remaining, purse and card counts; after "Lock in" the picks can still be changed until close (R-3).
- AC-4: At close, purse equals start minus summed costs, retained players are in the squad and absent from the pool, and RTM cards equal R minus retentions (R-4, R-5, R-7).
- AC-5: A Continue submit opens the window with no separate action; the close instant applies selections with no request, and an early close applies them once; a reschedule during the window with a start at or before the close is rejected, a later start accepted; a second submit changing the mode while open is rejected (R-5, R-16).
- AC-6: A schedule submit and an early close each add one admin audit entry, as does each Commissioner retention action, persisted before the reply; after restart the window state and close instant are unchanged (R-6).
- AC-7: A franchise with all slots of one tag used cannot RTM a player of that tag but can RTM one of another tag; a franchise with zero cards is not offered (R-7, R-8).
- AC-8: A won lot with an eligible previous franchise pauses at the hammer with an offer; with insufficient purse or a failed FR-44 guard, the lot sells with no offer (R-8).
- AC-9: Room config accepts the three timers within 5 to 120 s and rejects values outside; unset timers use 30, 20, 30 s; changing one changes only that step (R-8).
- AC-10: Pass and timeout at the offer both sell to the winner at the winning price with the card unspent (R-9).
- AC-11: A raise below the next increment, above the winner purse, or failing the guard is rejected; a second decision is rejected; timeout equals hold (R-10).
- AC-12: Match moves the player to the RTM franchise, debits the standing amount and the card, and leaves the winner purse unchanged; decline and timeout give the player to the winner at the standing amount, with the card kept (R-11).
- AC-13: Each RTM step above writes one event before its broadcast, a forced write failure broadcasts nothing and changes nothing, replayed intent ids add no event, and the audit RTM filter lists exactly these events (R-12).
- AC-14: Killing the server at each RTM step restores step, standing amount and remaining time; a new tab gets equal state; pausing freezes the RTM timer and Resume restores it (R-13).
- AC-15: The stub football pack runs a retention window and an RTM lot to settled with zero core changes, and no core file names a sport, tag or currency (R-14).
- AC-16: Re-opening an RTM-matched lot returns the card and the matched amount to the RTM franchise, leaves the winner purse at its pre-lot value, adds one audited event, and the re-opened lot starts at base price; re-opening an RTM-declined lot restores only the winner purse and squad as in 09 AC-7 (R-15).
- AC-17: Playwright at 390 and 1440 beside the mocks: schedule sheet, retention page, RTM raise, waiting and done steps, plus new tab and stale state (R-3, R-10, R-13, R-16).
- AC-18: In a Continue room with one returning and one new franchise, the new franchise has 0 RTM cards, no retention picks and is never offered RTM, while the returning franchise retains within limits and is offered RTM on its former player; a departed manager's player is in the pool and sells with no offer (R-1, R-3, R-7, R-8).
- AC-19: Continue with no franchise holding a previous squad is refused with a reason and nothing is scheduled; a retention close at or after the start is rejected and nothing is scheduled; a valid Continue schedules and opens the window in one audited action (R-16, R-6).
- AC-20: When close leaves the pool below the 06 minimum, the close still completes, the Commissioner sees a room-screen warning and one audit entry at once, the warning survives a restart and new tab, and go-live is still refused with start_refused (06 R-2); with a big enough pool no warning is shown or logged (R-17).

## Out of scope
- Season rollover and copying squads from a past room (FR-14); previous squads are Commissioner-assigned by hand only.
- Accelerated-round RTM and re-run of unsold lots (09); advisor lifelines during RTM; proxy bids (FR-51).
- Push notices for the window close or an RTM offer (21).

## Dependencies
- Design gap, drawn in the design source and approved before G2; no UI tasks until then: the schedule sheet Fresh/Continue toggle and retention close field with its error states (no previous squads, close not before start); manager retention states (editing, over limit, saved, closed); the new-franchise manager view during the window; Commissioner assign-previous-squads and cost-mode screen; the Commissioner's pool-below-minimum warning after close; RTM franchise invoke/pass and match/decline prompts (AuctionRtm has only the winner raise, waiting and done steps); RTM card display on squads. The Room `retention` button "Lock in N retentions" must read as save-and-edit, not final.
