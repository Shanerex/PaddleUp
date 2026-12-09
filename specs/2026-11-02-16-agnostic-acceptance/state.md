---
feature: 2026-11-02-16-agnostic-acceptance
phase: done
status: approved
g1: none
g2: approved:Shanerex:2026-12-09
g3: approved:Shanerex:2026-12-09
bump: none
next: a human merges the PR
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
- 2026-12-09 build: T-1..T-3 done: AgnosticSeasonCycleIT (server/src/test/java/com/paddleup/) drives room > invites > pool import > auction (sold, unsold, quota refusal) > summary + audit log > manual sheet > recompute x3 > standings, match view, breakdown on the stub pack; passes alone, make lint green
- 2026-12-09 build: T-4: ids and expected points read from PackService/pack rules; git diff main -- server/src/main web/src empty; full make test pending at this log line
- 2026-12-09 build: make test exit 0 (server verify + web 754 tests) and make lint green; phase verify
- 2026-12-09 verify: fix loop 1 CR-1..CR-5 applied to AgnosticSeasonCycleIT (tests only): standings rows found with orElseThrow, keeper total from the rules' own stats and scale, audit seqs equal the stored non-clock-step events, event total = audit entries + lot_opened/lot_resumed, auction clocks set explicitly; IT + CoreAgnosticTest and make lint green
- 2026-12-09 verify: rx:qa pass (AC-1..AC-5); /code-review CR-1..CR-5 fixed in fix loop 1, CR-6 open (CR-19 needs a spec id); review.md final; awaiting bump
- 2026-12-09 verify: human chose bump none; phase close
- 2026-12-09 close: no new knowledge files; rx-check done green; phase done
- 2026-12-09 close: /code-review medium on PR #26: 6 test nits fixed in AgnosticSeasonCycleIT (exact keeper breakdown ids, audit field-name check, role ids per element, BigDecimal stat values, Javadoc scope, final purse array); IT passes alone; g3 approved by Shanerex
