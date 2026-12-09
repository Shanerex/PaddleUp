---
status: final
---
# Review: 2026-11-02-17-retention-rtm

Four rounds of rx:qa, rx:security and /code-review medium on main...feature/2026-11-02-17-retention-rtm.

## Rounds 1-3 (summary)
- Round 1 failed: F-1 (auto-save instead of the approved Save button), F-5 (RTM waiting and done steps not shot), CR-1..CR-4 important, S-1 (scheduled event leaked previous squads). Fix loop 1 fixed F-1, F-5, S-1 and CR-1..CR-8, each with a test. R-7 was amended so that RTM matches count toward tag limits (CR-5).
- Round 2 failed on CR2-1 (pool-short counted kept players of removed franchises). Fix loop 2 fixed CR2-1..CR2-6.
- Round 3 failed on CR3-1 (pool writes racing the Continue freeze) and CR3-2 (retention_saved exposed franchiseId while the window is open). Auto loops were used up, so the human approved fix loop 3 for CR3-1..CR3-5 plus OPEN-1 (E2E_MOCKS pairs).

## Round 4 (tip 3e75091)
Ran: clean full make test (server 1391, web 732, 0 failures, under caffeinate) and make lint in fix loop 3. QA reran targeted tests, all green: RetentionSavedPrivacyTest, RtmRulesTest, AuctionAuditIT, RetentionWindowIT (22), RtmIT (13), RetentionStubPackIT, web audit.test.ts. e2e retention.spec green with E2E_MOCKS.

## QA
- Pass. AC-1..AC-20 hold, with no regressions.
- CR3-1: no code change was needed. PoolService.writable takes the room FOR UPDATE row lock (through guard.commissioner) before it checks retention_locked. A new RetentionWindowIT case holds the lock and shows the racing delete gets room_locked; the test fails if the lock is removed.
- CR3-2 fixed: retention_saved drops franchiseId for other managers while the window is open, in broadcast, replay and audit.
- CR3-3 accepted with no change (there is no WebSocket state; the REST refetch recomputes the warning). CR3-4 and CR3-5 fixed with tests.
- OPEN-1: rtm-waiting at 390 and rtm-done at 390 pair with mocks 3c/3ag. The only differences are by design (no currency symbol, shorter timer). Mock 3c has no 1440 frame.
- F-10 minor (AC-17): the 1440 rtm-done shot shows lot 2 open with no RTM card, so it does not pair with its mock (deferred in state.md).
- F-6, F-7, F-9 carry over as non-blocking.

## Security
- Pass. No blocking or major findings. S-1 and S-2 privacy holds. The hidesFranchise flag comes from server-side access, not from the client.
- S4-1 minor (AuctionViews.java:207-226, AuctionBroadcaster.java:51): all members still see that retention_saved events happen, and how many, while the window is open. That reveals roughly how many franchises have previous squads.
- Off-branch: web/package.json pins next 16.4.3, flagged by the dev server as vulnerable. The advisory was not looked up, so its severity is unconfirmed. Treat it as major until checked; it is a separate task.

## Code review (round 4, medium)
- CR4-1 nit (schedule-sheet.tsx:211): moving a Continue start to before the retention close shows "That time has already gone" (every 400 on startsAt is read as a past time).
- CR4-2 nit (RetentionViews.java:59): poolShort is sent to every manager in state and audit; R-17 says the warning goes to the Commissioner, and only the web room card hides it.
- CR4-3 nit (AuctionReducer.java:284): a Javadoc for window(...) sits above match(...).
- CR4-4 nit (AuctionService.java:370): RTM lot < 1 is refused with field "body" instead of "lot".

## Verdict
Round 4: pass (QA pass, security pass, code review nits only). Open for the human: F-10 (1440 rtm-done pair), S4-1, CR4-1..CR4-4, the Next.js advisory (off-branch).
