---
status: draft
---
# QA review: 2026-11-02-15-pwa-offline (re-verify after fix loop 2)
Ran: `cd web && npm test` 846/846 green (72 files); `npm run lint` clean. Server suite and e2e not run (builder ran e2e 6/6 on a production build, per state.md).
- AC-1 PASS: sw.test.ts "saves the standings and squads pages and serves them offline", "saves a page it is asked to" (link arrival); saved.test.ts and offline-banner.test.tsx cover the saved-at time; e2e "reopens offline, by reload and new tab" (read, not re-run).
- AC-2 PASS with approved deviation: network-first proven by "never returns the cached copy and refreshes it"; non-GET, /api/me, auth, ws never cached (classify + tests). The `/auction` state read IS cached, only for a standings/squads referrer (tests at sw.test.ts:238 and :251); the auction screen never gets a saved copy. Human approved (state.md).
- AC-3 PASS: "serves the offline page for a navigation that fails with nothing saved"; "serves the auction screen's navigation from the network only"; e2e fallback and nav-link-to-auction tests.
- AC-4 PASS: client.saved.test.ts clears before and after the sign-out POST (also on failure), on verify code/link and on a 401 from /api/me; sw tests "sign-out that lands during the put deletes what was just put" and "clears everything saved on a clear message".
- AC-5 PASS (web part): manifest not in the diff; lifecycle tests drop old cache versions and keep the offline page; installability e2e exists. `make test` server half not run here.
- CR-11 FIXED: client.clock.test.ts (a saved copy is ignored for the server clock); sw `stamped()` drops Date.
- CR-12 FIXED: layout.tsx crossOrigin="anonymous" with layout.test.ts; sw test keeps a CORS stylesheet answer.
- CR-13 FIXED: `trim` keeps /_next/static files that saved pages reference; two tests (kept, then freed).
- CR-14 FIXED: signOut clears again in `finally`; client.saved.test.ts covers success and failure.
- CR-15 FIXED: sw `forget` on 401/403/404; test "forgets a saved read on a 404 too".
- CR-16 FIXED: per-read tracking in saved.ts; test keeps the banner until every read is live. Matches the logged deviation.
- CR-17 FIXED: `loadedByBrowser` gate; saved.test.ts both cases.
- CR-18 FIXED: continue-redirect awaits clearSavedData before router.replace; test blocks on a pending promise.
- T-1..T-5 all have code and tests; e2e T-5 not re-run by me.
- Design: web/public/offline.html matches Home `offlinePage` (card radius 28 + shadow, 72px icon tile, 24px/800 title, copy, 48px brand button, dark tokens); built-offline-page-390/1440 sit beside mock-11a. Only difference: system font (documented, a static page cannot reference hashed next/font files).
- Design: pair-390/1440 standings and squads show the banner (cloud_off, "You're offline.", saved-at time) as in Room `offline`; the data differs only because the e2e room is seeded. Non-blocking: the 390 standings shot has no bottom tab bar where the mock has one; no bottom nav is in this branch's diff, so it is not caused by this feature.
- Note: App Screens 11a title text in mock-11a-offline-page.png says "pending approval" (Home.dc.html comment too); the committed App Screens label says "approved". Harmless.
Verdict: PASS. Blocking AC-n: none.
