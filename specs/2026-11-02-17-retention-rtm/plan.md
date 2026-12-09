---
status: final
---
# Plan: 2026-11-02-17-retention-rtm

## Approach
Setup lives in rooms; the window and RTM live in the auction event log. Before scheduling, the Commissioner assigns previous squads and costs in rooms (R-1, R-2), each a room_log entry. The Continue schedule submit freezes a retention snapshot into the `scheduled` event (R-5, R-16), so picks, close, cards and the pool warning are runner intents and tick steps that replay like every other event (R-6, R-17). Go-live starts purses, squads and the lot queue from the closed window (R-4, R-5). The hammer can turn into an RTM sub-state of a live lot with three timers (R-8 to R-13), and the re-open control undoes it (R-15). Server work comes first, then UI against the screens approved 2026-12-04. G2 answers: one spec, no split; option A. "Open retention" is removed: the window opens only with a Continue schedule (R-5), so room state `retention` is no longer entered.

## Options considered
- A (chosen): rooms setup plus window and RTM in the one auction log. Replay, audit, tick timers and intent ids come for free (decision 2026-11-17-controls-as-runner-intents-in-one-log). Cost: a bigger reducer and a pre-live sub-state on `scheduled`.
- B: window in rooms (room state `retention`, own close scheduler, room_log audit), RTM in auction. A second timer and recovery path, a schedule submit split over two transactions.
- C: a new `retention` module behind ports. B's split plus a new module boundary; not worth it for v1.

## Design
Pack (packs):
- `PresetDto.Retention` gains optional `defaultMode` (`fresh`|`continue`, absent = fresh), validated; it preselects the sheet (R-16).
- The cricket pack sets it; the stub football pack in tests gets a retention block (R-14).
- Pack `rtmCards`, `rtmFromSeason` and `rtmCounterRaise` are unused: R-7 and R-10 define cards and the single raise.

Rooms (rooms):
- `V16__retention.sql` (next free V at rebase; 19 may take V16) adds `room_previous_squads(room_id, franchise_id, pool_player_id, custom_cost)`, PK (room_id, pool_player_id), FK to franchises with cascade.
- `RoomConfigDto.retention` keeps R and tag limits and adds `costMode` (`slab`|`custom`).
- `RoomConfigDto` adds `rtmInvokeSeconds`, `rtmRaiseSeconds`, `rtmMatchSeconds`: absent reads 30/20/30, `RoomConfigValidator` allows 5-120 (R-8, AC-9).
- `rooms.service.PreviousSquadService` + `rooms.controller.PreviousSquadController`:
  - `PUT /api/rooms/{id}/previous-squads/{franchiseId}` sets player ids and custom costs; `GET` lists all.
  - Commissioner only; refused once the room is `auction_scheduled` or later, or for a non-franchise (R-1, R-2, AC-1, AC-2).
  - Each save writes a room_log `retention_*` entry in the same transaction (R-6).
- `RoomStateMachine`: `next(SETUP)` and `nextOverRest` drop `RETENTION`, so the advance endpoint (`TransitionController`) refuses setup->retention. A legacy room already in `retention` can still be scheduled.
- Retention config edits use the existing `saveConfig`; retention fields are refused after a schedule exists.
- Pool writes (`PoolController` paths) refuse removing or editing a snapshot player (previous-squad member) while the window is open (G2 answer; R-5).
- `AuctionRoomPort` gains:
  - `retentionInputs(roomId)`: mode default, R, tag limits, cost mode, slabs, previous squads and costs, tag keys per pool player.
  - `poolRefusal(roomId, excludedPoolPlayerIds)` for R-17.
  - `retentionLog(roomId)`: room_log retention entries, merged into the audit admin filter (G2 answer; AC-6).
  - A window-open flag the auction sets and clears, so the pool guard above can read it.

Auction (auction):
- `ScheduleRequest` adds `mode` (`fresh`|`continue`, null = pack default) and `retentionCloseAt`. `AuctionRunner.schedule`:
  - Refuses Continue with no previous squad, or a close not before the start (AC-19).
  - Fresh: a `scheduled` event with `mode: fresh`, no snapshot (AC-1). Continue: one `scheduled` event with `{mode, closeAt, snapshot}` (AC-5).
  - Reschedule refuses a start at or before an open close and any mode change (AC-5).
- New EventKinds:
  - Window: `retention_saved`, `retention_closed`, `pool_short`.
  - RTM: `rtm_offered`, `rtm_invoked`, `rtm_passed`, `rtm_raised`, `rtm_held`, `rtm_matched`, `rtm_declined`, `rtm_reversed`; a timeout is the matching kind with `timeout: true` (R-12).
- `auction.util.RetentionRules` (pure, unit-tested without Spring):
  - Slab cost by pick order per tag, or the custom cost.
  - Limits: own previous squad only, at most R, tag limits.
  - Per-franchise summary: used and remaining per tag, purse after retention, cards (R-3, R-4, R-7).
- `POST /api/rooms/{id}/auction/retention` (intent id, picks): replaces the manager's pick set; a runner intent, refused unless the window is open (R-3).
- Close:
  - `TimerRules` closes at `closeAt`; the `close_retention` control is the early close (09 control path, admin audit).
  - `retention_closed` carries applied picks, costs, cards and tag retentions per franchise, and `prevFranchise` per unretained pool player.
  - If `poolRefusal` is not empty, `pool_short` follows in the same task (R-5, R-17).
- Go-live (`AUCTION_STARTED` build in `AuctionRunner`):
  - Drops retained players from the lots; seeds purses minus costs and squads with retained entries (`SquadEntry.retained`).
  - Freezes the three RTM timers and `prevFranchise` per lot into the go-live payload (decision 2026-11-13-squad-rules-frozen-in-go-live-event).
- `auction.service.RtmRules` (pure) offers RTM at the hammer when (R-7, R-8):
  - The lot is won and the prev franchise holds a card, with tag retentions below the limit for the lot's tags.
  - Its purse covers the price, and the existing `BidGuard`s pass with it as a hypothetical bidder (G2 answer; no new rules).
  - Then `rtm_offered` is emitted instead of `lot_sold`.
- `AuctionState.rtm`: step, rtmFranchise, winner, standing, deadline, heldMs; the deadline freezes on pause and is rebuilt on replay (R-13).
- `lot_sold` follows `rtm_passed`, `rtm_matched` or `rtm_declined` with the final buyer and amount. Bids, passes, skips and other intents are refused while `rtm` is set (matrix).
- `POST .../auction/rtm` (intent id, `action`: invoke|pass|raise|hold|match|decline, `amount`): checks on actor and step, one decision per step (R-9 to R-11).
- Re-open (09) of an RTM-matched lot logs `rtm_reversed` (card and matched amount back), then `lot_reopened`; each touches only its own franchise purse (AC-16).
- `AuditViews`:
  - RTM kinds go to Filter.RTM, detail `amount`, `timeout`, `step`. `scheduled` adds `mode` and `closeAt`.
  - `retention_closed` and `pool_short` go to ADMIN, which also merges `retentionLog` entries by time (AC-6, AC-13).
- `AuctionStateDto` adds `retention` (status, closeAt, viewer summary, all summaries for the Commissioner, poolShort), `rtm` (step, franchises, standing, deadline) and cards per franchise; all server-computed and in full state for a new tab (R-13, AC-14).

Web:
- `web/src/rooms/schedule-sheet.tsx`: Fresh/Continue and the close field.
- New pages `web/src/app/rooms/[roomId]/retention/` (manager and Commissioner) and `.../previous-squads/`.
- `web/src/app/rooms/[roomId]/room-view.tsx`: drop the `ADVANCE.retention` "Open retention" CTA and its confirm (`sheetAdvance` retired). Setup CTAs become "Schedule auction" (primary) and "Previous squads"; the setup and pool rails gain a Commissioner "Previous squads" item.
- `web/src/app/rooms/[roomId]/auction/rtm-panel.tsx` for all steps; room-view warning banner; squads RTM cards row.
- Amounts use the pack display unit with no currency symbol (for example "18 Cr"), matching the mocks (R-14).
- Regenerate `web/src/api/generated.ts`.

Design refs (screens approved 2026-12-04):
- App Screens 10a-10m, Room: `prevSquads`, `prevSquadsCustomCost`, `sheetScheduleContinue`, `sheetScheduleNoPrev`, `sheetScheduleCloseLate`, `retentionEditing`, `retentionOverLimit`, `retentionSaved`, `retentionClosed`, `retentionNewFranchise`, `retentionCommissioner`, `poolShortWarning`, `squadLive` with the RTM chip.
- Auction Explorations 3af-3ag: Auction A scenes `rtmOffer` and `rtmMatch`; AuctionRtm isOffer/isMatch beside its raise, waiting and done steps.
- AuctionSquad: the RTM cards row.

## Architecture changes
Patch to docs/knowledge/architecture.md (human approves; not a task):
- Rooms: append "Previous squads live in `room_previous_squads` (Commissioner-set before schedule, room_log audited; pool edits to them refused while the window is open). Config adds `rtmInvokeSeconds`/`rtmRaiseSeconds`/`rtmMatchSeconds` (absent 30/20/30 s, range 5-120). AuctionRoomPort adds `retentionInputs`, `poolRefusal(excluded)` and `retentionLog`. Room state `retention` is no longer entered: setup moves straight to `auction_scheduled`, and the window is an auction sub-state."
- Auction engine: append "Retention window and RTM are in the event log. A Continue `scheduled` event freezes the retention snapshot, picks are runner intents, and `retention_closed` (tick or early-close control) fixes purses, squads, cards and prev franchise, which go-live applies. RTM is a sub-state of a live lot with three frozen timers; `lot_sold` follows its settlement. The audit admin filter merges room_log retention entries."
- Sport Packs: append "Preset `retention.defaultMode` (fresh|continue) preselects the schedule mode. `rtmCards`, `rtmFromSeason` and `rtmCounterRaise` are unused."

## Risks
- A pool reset could still drop snapshot players. Mitigation: the window-open pool guard refuses it, and close skips missing ids.
- The reducer grows two sub-states. Mitigation: a replay test per matrix cell, replaying earlier refusals before the new event (learning 2026-11-19).
- RTM eligibility through a hypothetical bid in `BidGuard`s. Mitigation: a bidder override parameter only, no new rules.
- Migration number clash with 19 auction-summary. Mitigation: next free V at rebase; never edit an applied one.
- Merged audit ordering across two logs. Mitigation: room_log entries all predate the `scheduled` event, so they sort first.
- Agnostic lint trips on copy. Mitigation: tags and currency come from the snapshot; mock copy goes through check-agnostic (learning 2026-11-04).
- Legacy rooms already in state `retention`. Mitigation: they can still be scheduled; the phase strip in room-view keeps the label for them.
