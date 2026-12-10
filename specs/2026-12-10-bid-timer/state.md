---
feature: 2026-12-10-bid-timer
phase: requirements
status: draft
g1: none
g2: none
g3: none
bump: none
next: when the design branch is merged: git switch -c feature/2026-12-10-bid-timer main, then /rx:next (pm drafts requirements.md)
---
# State: 2026-12-10-bid-timer

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-12-10 intake: feature created by the owner as a P0 addition before deployment; full lane (a timer that changes mid-auction has a lifetime); build order in docs/roadmap.md "P0 additions"
- 2026-12-10 intake: scope: FR-43 amended; module: rooms (config, validator), auction (event, reducer, views, controls), web
- 2026-12-10 intake: depends on: 2026-11-02-09-auction-controls, 2026-11-02-17-retention-rtm (both merged)
- 2026-12-10 intake: why: rooms want a faster or slower auction than the fixed clock; today openSeconds/bidSeconds exist in room config but no UI sets them and they freeze at go-live.
- 2026-12-10 intake: who: the Commissioner sets it; every manager sees it.
- 2026-12-10 intake: rule: ONE value, the lot timer, used both for the opening clock (wait for the first bid) and for the reset after each bid. Range 5-30s, steps of 1, default 10s. The gap between lots and the RTM step timers are unchanged.
- 2026-12-10 intake: entry points: Room settings, Squad rules section (until the auction goes live), and the auction Controls sheet (live or paused). A change during the auction starts with the next lot; the open lot keeps its clock. Each change is a Commissioner intent, persisted to the event log before broadcast, shown in the audit log, and announced to every manager.
- 2026-12-10 intake: restart: the timer in force is rebuilt from the log; a lot resumed after a restart uses the timer in force for that lot.
- 2026-12-10 intake: existing rooms: the plan decides how stored openSeconds/bidSeconds map to the one value (owner suggestion: bidSeconds clamped to 5-30) and whether the old fields stay in the API.
- 2026-12-10 intake: requirements need a state x entry-point matrix (lobby, live open lot, between lots, paused, RTM hold, adjourned, resume lobby, accelerated round, ended) x (Room settings, Controls sheet, restart).
- 2026-12-10 intake: PRD: FR-43 text updated in this spec (T_open and T_bid become one lot timer, 5-30s, default 10s, Commissioner-editable during the auction, effective next lot).
- 2026-12-10 intake: design refs: Home settings:squad Lot timer row (App Screens 8r); Auction A scenes timer (Controls row + Lot timer sheet, Explorations 3ah) and timerChanged (manager notice, 3ai). Approved by the owner 2026-12-10 on the design branch design/2026-12-10-timer-upcoming-lots.
- 2026-12-10 intake: done-when: the Commissioner sets 5-30s before and during the auction; out-of-range is refused by the server; a mid-auction change applies from the next lot for every client, survives a restart, and is in the audit log; managers see the notice; the advisor never pauses the timer.
