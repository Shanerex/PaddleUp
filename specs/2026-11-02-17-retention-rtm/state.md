---
feature: 2026-11-02-17-retention-rtm
phase: build
status: draft
g1: approved:Shanerex:2026-12-04
g2: approved:Shanerex:2026-12-06
g3: none
bump: none
next: /rx:next verify (qa, security, /code-review; checklist: changed flows beside mocks done in T-33)
---
# State: 2026-11-02-17-retention-rtm

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-11-02..12-04 intake: FR-30, FR-31, FR-32, FR-49; rooms + auction; depends on 09 and 10; who: Commissioner (previous squads, costs), Managers (retain, RTM); done-when: window enforces tag limits and costs, RTM cards, hammer RTM as logged events; handover from 09: RTM audit kinds land here
- 2026-12-04 requirements: manual previous squads; picks editable to close; UTC close and early close; custom cost per player; card burns on match only; three timers 30/20/30 s (5-120); Fresh or Continue in the schedule sheet; pool-below-minimum warning (R-17); g1 approved
- 2026-12-04 plan: brief answered: option A (setup in rooms, window+RTM in auction log); one spec, 33 tasks; pre-schedule audit via room_log; pool edits refused while open; RTM guard reuses BidGuards; design-gap state names accepted; pass 2 sent
- 2026-12-04 plan: plan.md (92 lines) + tasks.md (33 tasks) final, option A; G2 waits on design-gap screens being drawn and approved
- 2026-12-04 plan: design gap drawn (App Screens 10a-10m, Auction Explorations 3af-3ag, AuctionRtm, AuctionSquad, README index) and approved by Shanerex; 'Open retention' removed from setup (human decision); architect folding into plan/tasks
- 2026-12-06 plan: g2 approved by Shanerex; phase build, rx:dev dispatched
- 2026-12-06 build: server T-1..T-24 done (V16__retention.sql; window and RTM in the auction log; retained lots numbered after played lots, never queued; pack default mode: cricket fresh, stub continue; schedule helper in ITs sends mode fresh)
- 2026-12-06 build: UI T-25..T-32 done with vitest; decisions: retention page saves on every tap (server computes every number, no Save button); amounts via formatUnit (no currency symbol); previous squads page shows no season points (no data)
- 2026-12-06 build: T-33 done: web/e2e/retention.spec.ts green at 390 and 1440 beside mocks 10a-10m, 3af-3ag (RTM card floats over the held lot as in the mock; mock shows a currency symbol, ours shows none by decision); deferred to verify: AuctionRtm raise step has no numbered frame to pair; poolShortWarning shot needs a small pool (covered by vitest and RetentionWindowIT); room-view legacy `retention` state keeps its label only
