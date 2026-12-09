---
feature: 2026-11-02-17-retention-rtm
phase: done
status: approved
g1: approved:Shanerex:2026-12-04
g2: approved:Shanerex:2026-12-06
g3: approved:Shanerex:2026-12-07
bump: minor
next: open a PR; a human merges
---
# State: 2026-11-02-17-retention-rtm

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-11-02..12-06 intake..build (summary): FR-30/31/32/49, rooms + auction; g1 2026-12-04 (manual previous squads, picks editable to close, custom cost, card burns on match only, timers 30/20/30 s, Fresh/Continue, R-17 pool warning); plan option A (setup in rooms, window+RTM in auction log), 33 tasks, design gap 10a-10m/3af-3ag drawn and approved; g2 2026-12-06; T-1..T-33 done (V16__retention.sql, vitest, e2e retention.spec at 390/1440)
- 2026-12-06 verify rounds 1-2 (summary): round 1 fail (F-1 Save button restored as approved, F-5, S-1 previous squads private until close, CR-1..CR-8); R-7 amended (RTM matches count toward tag limits); round 2 fail on CR2-1; fix loops 1-2 fixed all with tests
- 2026-12-07 verify round 3 (summary): QA and security pass; CR3-1, CR3-2 important blocking; auto loops exhausted, blocked for human
- 2026-12-07 verify: human: manual fix loop 3 for CR3-1, CR3-2 + nits CR3-3..CR3-5; OPEN-1 run E2E_MOCKS (human approves the mock server); clean full make test; fix loop 3 dispatched
- 2026-12-07 verify: fix loop 3 done (4 commits): CR3-1 pool writes already take the room row lock via guard.commissioner before reading retention_locked, so no code change; added an IT that holds the lock, starts a delete, sets retention_locked and commits (delete gets room_locked; fails if the lock is removed) plus a doc note; CR3-2 retention_saved drops franchiseId for other managers while the window is open in broadcast, replay and audit (Commissioner and owner keep it; web audit text 'A franchise saved retention picks'); CR3-3 no change: the server has no WebSocket state, the client refetches REST state (which recomputes the pool warning) on every non-patched event; CR3-4 own 400 text for an unknown negative audit cursor; CR3-5 duplicate purse check removed from RtmRules.eligible (PurseGuard covers it); OPEN-1 e2e retention.spec green with E2E_MOCKS (pairs: 390 rtm-waiting, 390 rtm-done, 1440 rtm-done; 3c has no 1440 frame); clean full make test (server 1391, web 732, 0 failures) and make lint green under caffeinate
- 2026-12-07 verify: deferred to verify round 4: 1440 rtm-done 'ours' shot misses the transient RTM card (the match card is gone after the 390 shot, spec shoots sizes in sequence); a connected Commissioner does not refetch state after fixing the pool on the pool page until it returns to the room; a Commissioner no longer gets the franchise on the retention_saved broadcast while open (state refetch supplies it)
- 2026-12-07 verify: verify round 4 dispatched (tip 3e75091)
- 2026-12-07 verify: round 4 pass: QA pass (F-10 minor: 1440 rtm-done pair lacks RTM card), security pass (S4-1 minor event count; Next.js 16.4.3 advisory off-branch), /code-review CR4-1..CR4-4 nits; review.md merged; awaiting g3 and bump
- 2026-12-07 verify: g3 approved by Shanerex, bump minor; human: fix CR4-1..CR4-4 before close; F-10 accepted (1440 rtm-done screenshot gap), S4-1 accepted (event counts visible); fix loop 4 dispatched
- 2026-12-07 verify: fix loop 4 done (6 commits): CR4-1 start refusal told apart by the server message (retention close vs past), CR4-2 poolShort, pool_short audit row and event reason Commissioner-only, CR4-3 Javadoc moved, CR4-4 RTM lot<1 on field lot; tests first; make test green (web 733, server 1398 from reports, 0 failures), make lint green
- 2026-12-07 close: knowledge written (decisions: previous squads private until close, RTM matches count toward tag limits; learnings: viewerless broadcast redaction, host sleep stalls full runs); state log collapsed; rx-check done: requirements.md 83 lines over cap 60 (since g1), not mechanical, blocked for human
- 2026-12-07 close: requirements.md trimmed to 60 lines (R/AC text unchanged; matrices one line per state; dependencies folded into Problem), approved by Shanerex; rx-check done green; phase done
