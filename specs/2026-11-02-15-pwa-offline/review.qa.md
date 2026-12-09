---
status: draft
---
# QA review: 2026-11-02-15-pwa-offline (final re-verify after fix loop 3)
Ran: `cd web && npm test` 861/861 green (74 files); `npm run lint` clean. Server suite and e2e not run (builder ran the production-build e2e 6/6, per state.md); e2e specs read only.
- AC-1 PASS: sw.test.ts "saves the standings and squads pages and serves them offline", "saves a page it is asked to"; saved.test.ts and offline-banner.test.tsx cover the saved-at time; e2e "reopens offline, by reload and new tab".
- AC-2 PASS with approved deviation: "never returns the cached copy and refreshes it"; non-GET, /api/me, auth, ws never cached. Auction-state read cached only for standings/squads referrers (sw.test.ts "keeps the auction state for a squads page only", "does not keep ... when the auction screen asks"); live feed never uses it (CR-21).
- AC-3 PASS: "serves the offline page for a navigation that fails with nothing saved"; "serves the auction screen's navigation from the network only"; e2e fallback and nav-link-to-auction tests; offline page matches approved mock 11a (shots built-offline-page-390/1440).
- AC-4 PASS: client.saved.test.ts (clear before and after sign-out POST, verify code/link, 401); sw tests "clears everything saved on a clear message", "sign-out ... during the put deletes what was just put"; e2e sign-out test.
- AC-5 PASS (web part): no manifest file in the branch diff; lifecycle tests drop old cache versions on activate; installability e2e exists. Server half of `make test` not run here.
- CR-19 FIXED: saved.test.ts "asks the worker even for a page the browser loaded itself when no worker controls the tab" and "asks only for a client-side arrival".
- CR-20 FIXED: sw.test.ts it.each over opaqueredirect and followed redirect clears pu-data (tests in "does not save a redirect" block).
- CR-21 FIXED: client.live.test.ts getAuction(id,"live") rejects 503 on x-pu-saved-at, no clock or banner; useLive.test.tsx asserts the "live" call.
- CR-22 FIXED: squads-view.test.tsx "keeps the reconnecting note, not the saved banner, while the live snapshot is on screen" and the saved-copy counterpart.
- CR-23 FIXED: sw.test.ts it.each 500/502/503/504 serves saved copy; "passes a 5xx through when nothing is saved".
- CR-24 FIXED: saved.test.ts "ignores a late answer to a read the previous page started".
- CR-25 FIXED: quick.md Design refs now lists Home `offlinePage` (11a); quick.md read, line 11.
- CR-26 ACCEPTED: lot-stats.spec.ts typing fix is test-only, logged in state.md as done in this spec; not a QA blocker.
- Note: middleware.ts matcher gains offline.html (static page reachable signed out); no dedicated unit test, covered by e2e fallback only. Non-blocking.
- T-1..T-5 all have code and tests.
Verdict: PASS. No blocking ACs.
