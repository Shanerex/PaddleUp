---
feature: 2026-11-02-17-retention-rtm
phase: build
status: draft
g1: approved:Shanerex:2026-12-04
g2: approved:Shanerex:2026-12-06
g3: none
bump: none
next: rx:dev builds tasks.md T-1..T-33
---
# State: 2026-11-02-17-retention-rtm

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-11-02 intake: feature created, pre-seeded from docs/PaddleUp_PRD.md; build order in docs/roadmap.md
- 2026-11-02 intake: scope: FR-30, FR-31, FR-32, FR-49; module: rooms, auction
- 2026-11-02 intake: depends on: 2026-11-02-09-auction-controls, 2026-11-02-10-squads
- 2026-11-02 intake: why: season 2 and real-team mirroring need retentions and right-to-match.
- 2026-11-02 intake: who: Commissioner (assigns previous squads, sets costs); Managers (retain, use RTM).
- 2026-11-02 intake: done-when: a retention window enforces per-tag limits and deducts slab or custom costs; RTM cards are computed; at the hammer RTM is offered with a decision timer, one final raise, then match or decline, all as logged events.
- 2026-12-04 intake: handover from 09-auction-controls: RTM audit-log kinds land here. Design refs: Room `retention` (Room.dc.html, App Screens), AuctionRtm.dc.html, Auction A Spotlight RTM steps (rtmStep, rtmRaise, rtmDecline). Only one retention screen exists: pm lists missing retention states (Commissioner assign/costs, manager view, window closed) as a design gap to draw before G2.
- 2026-12-04 requirements: branch feature/2026-11-02-17-retention-rtm created; pm pass 1 dispatched
- 2026-12-04 requirements: brief answered: manual prev squads; picks editable to close; UTC close + early close; custom cost per player; card burns on match only; three separate RTM timers; offer only if purse+guard pass; re-open restores card+purses; pass 2 sent
- 2026-12-04 requirements: G1 feedback: Fresh vs Continue mode in schedule sheet; per-franchise previous squads (new franchises 0 retentions/cards); timers 30/20/30 s, 5-120 s confirmed; pm revising
- 2026-12-04 requirements: R-17/AC-20 pool-minimum warning added; g1 approved by Shanerex; phase plan, architect pass 1 dispatched
- 2026-12-04 plan: brief answered: option A (setup in rooms, window+RTM in auction log); one spec, 33 tasks; pre-schedule audit via room_log; pool edits refused while open; RTM guard reuses BidGuards; design-gap state names accepted; pass 2 sent
- 2026-12-04 plan: plan.md (92 lines) + tasks.md (33 tasks) final, option A; G2 waits on design-gap screens being drawn and approved
- 2026-12-04 plan: design gap drawn (App Screens 10a-10m, Auction Explorations 3af-3ag, AuctionRtm, AuctionSquad, README index) and approved by Shanerex; 'Open retention' removed from setup (human decision); architect folding into plan/tasks
- 2026-12-06 plan: g2 approved by Shanerex; phase build, rx:dev dispatched
