---
feature: 2026-11-02-16-agnostic-acceptance
phase: build
status: draft
g1: none
g2: approved:Shanerex:2026-12-09
g3: none
bump: none
next: rx:dev builds quick.md tasks
---
# State: 2026-11-02-16-agnostic-acceptance

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-11-02 intake: feature created, pre-seeded from docs/PaddleUp_PRD.md; build order in docs/roadmap.md
- 2026-11-02 intake: scope: NFR-12 (P0 exit criterion); module: tests only
- 2026-11-02 intake: depends on: 2026-11-02-09-auction-controls, 2026-11-02-10-squads, 2026-11-02-14-leaderboard
- 2026-11-02 intake: why: proves the core is sport-agnostic, which is the P0 exit criterion.
- 2026-11-02 intake: who: developers and CI.
- 2026-11-02 intake: done-when: an automated test loads the stub football pack and runs a scripted room > auction > manual stats > scoring cycle with zero core code changes, inside make test.
- 2026-12-09 plan: CR-19 (deferred from 11: one shared rule validator) not taken: it changes main source and this spec is tests only; left for a post-P0 cleanup spec
- 2026-12-09 plan: quick.md written (quick lane, AC-1..AC-5, T-1..T-4), no UI; awaiting g2
- 2026-12-09 plan: g2 approved by Shanerex; phase build
