---
status: final
---
# Tasks: 2026-11-02-17-retention-rtm

## Tasks
Server first, then UI; UI amounts use the pack display unit with no currency symbol ("18 Cr").
- [x] T-1 (AC-2, AC-15): pack `retention.defaultMode` optional field and validation; cricket pack sets it; stub football pack gets a retention block
- [x] T-2 (AC-9): RoomConfigDto rtmInvoke/Raise/MatchSeconds, defaults 30/20/30, validator 5-120, unit tests per field
- [x] T-3 (AC-1): migration V16__retention.sql (next free V at rebase): room_previous_squads with PK and franchise FK
- [x] T-4 (AC-1, AC-6): PreviousSquadService/Controller: Commissioner sets a franchise's previous squad; non-franchise and after-schedule rejected; room_log entry per save; RoomStateMachine drops setup->retention so the advance endpoint refuses it
- [x] T-5 (AC-2, AC-6): retention costMode, R, tag limits and custom costs editable via saveConfig/previous squads until schedule, rejected after; each audited
- [x] T-6 (AC-2, AC-3, AC-4, AC-7): pure RetentionRules: slab by pick order and tag, custom cost, own-player/R/tag checks, summary and cards; unit tests
- [x] T-7 (AC-1, AC-19): AuctionRoomPort.retentionInputs; ScheduleRequest mode + retentionCloseAt; Fresh schedules with no snapshot; Continue refusals (no previous squad, close not before start)
- [x] T-8 (AC-5, AC-6): Continue submit writes one audited `scheduled` event with mode, closeAt and snapshot, persisted before reply; window open with no other action
- [x] T-9 (AC-5): reschedule while open refuses a start at or before close and any mode change; later start accepted
- [x] T-10 (AC-3): retention picks intent (REST, intent id) on the runner: replace-all save, refused outside open window, reason per violation; state dto shows server summary
- [x] T-11 (AC-4, AC-5): close at closeAt by tick and early `close_retention` control; `retention_closed` applies once with costs, cards, prevFranchise; pool edits to snapshot players refused while open
- [x] T-12 (AC-20): poolRefusal(excluded) port; `pool_short` event after close, warning in state dto, audit entry, survives restart; none when pool is big enough
- [x] T-13 (AC-4, AC-18): go-live seeds purses minus costs and retained squad entries, drops retained lots, freezes RTM timers and prevFranchise per lot
- [x] T-14 (AC-6): audit admin lists scheduled (mode, closeAt), early close, retention_closed, pool_short and merged room_log retention entries; restart keeps window and close instant
- [x] T-15 (AC-7, AC-8): pure RtmRules eligibility (card, tag limit, purse, existing BidGuards with RTM franchise as hypothetical bidder); unit tests
- [x] T-16 (AC-8, AC-18): hammer emits rtm_offered instead of lot_sold when eligible, else sells as before; departed and new franchises never offered
- [x] T-17 (AC-10): RTM intent invoke/pass; pass and T_invoke timeout sell to winner at winning price, card unspent
- [x] T-18 (AC-11): raise/hold by winner once; raise below next increment, over purse or failing guard rejected; T_raise timeout = hold
- [x] T-19 (AC-12): match/decline; match moves player, debits standing, burns card, winner purse unchanged; decline and T_match timeout sell to winner at standing
- [x] T-20 (AC-9, AC-14): each step uses its own frozen timer; pause freezes the RTM deadline and resume restores it; other bids, passes and skips refused during RTM
- [x] T-21 (AC-13): every RTM step persisted before broadcast; forced write failure broadcasts and changes nothing; replayed intent ids add nothing; audit RTM filter lists exactly RTM kinds
- [x] T-22 (AC-14): reducer replay tests killing at each RTM step restore step, standing and remaining time; new tab full state equal
- [x] T-23 (AC-16): re-open of RTM-matched lot logs rtm_reversed (card + amount back) then lot_reopened at base price, RTM offered again; declined lot as 09 AC-7
- [x] T-24 (AC-15, AC-18): integration tests: stub football pack runs window and RTM lot to settled; returning vs new franchise vs departed player; check-agnostic passes
- [x] T-25 (AC-17, AC-19): regenerate API types; schedule sheet Fresh/Continue + close field and error states. Design refs: App Screens 10a-10m Room sheetSchedule, sheetScheduleContinue, sheetScheduleNoPrev, sheetScheduleCloseLate
- [x] T-26 (AC-1, AC-2): Commissioner previous squads and cost mode page; room-view drops "Open retention" (ADVANCE.retention, sheetAdvance retired), setup CTAs Schedule auction + Previous squads, setup and pool rails gain Previous squads. Design refs: App Screens 10a-10m Room prevSquads, prevSquadsCustomCost
- [x] T-27 (AC-3, AC-17): manager retention page (editing, over limit, saved, closed, new franchise). Design refs: App Screens 10a-10m Room retentionEditing, retentionOverLimit, retentionSaved, retentionClosed, retentionNewFranchise
- [x] T-28 (AC-4, AC-5): Commissioner view of all selections with Close early; lobbyReschedule close error. Design refs: App Screens 10a-10m Room retentionCommissioner; Room lobbyReschedule
- [x] T-29 (AC-20): room-screen pool-below-minimum warning. Design refs: App Screens 10a-10m Room poolShortWarning
- [x] T-30 (AC-10, AC-12, AC-17): RTM franchise invoke/pass and match/decline prompts. Design refs: Auction Explorations 3af-3ag Auction A rtmOffer, rtmMatch; AuctionRtm isOffer, isMatch
- [x] T-31 (AC-11, AC-17): winner raise/hold, waiting and done steps with live timer. Design refs: AuctionRtm.dc.html raise, waiting, done; Auction A Spotlight rtmRaise
- [x] T-32 (AC-7, AC-13): RTM cards on squads and RTM rows in audit filter. Design refs: App Screens 10a-10m Room squadLive RTM chip; AuctionSquad RTM cards row; audit RTM filter (09)
- [ ] T-33 (AC-17): Playwright at 390 and 1440 beside mocks for sheet, retention, previous squads, RTM offer/raise/match/done, new tab and stale state
