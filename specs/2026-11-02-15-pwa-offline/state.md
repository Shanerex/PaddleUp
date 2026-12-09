---
feature: 2026-11-02-15-pwa-offline
phase: verify
status: ready
g1: none
g2: approved:Shanerex:2026-12-09
g3: none
bump: none
next: rx:qa and rx:security verify the branch; then /code-review and G3
---
# State: 2026-11-02-15-pwa-offline

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-11-02 intake: feature created, pre-seeded from docs/PaddleUp_PRD.md; build order in docs/roadmap.md
- 2026-11-02 intake: scope: FR-111; module: web
- 2026-11-02 intake: depends on: 2026-11-02-07-auction-screen, 2026-11-02-14-leaderboard
- 2026-11-02 intake: why: the PWA must be useful on a flaky phone connection.
- 2026-11-02 intake: who: all room members on mobile.
- 2026-11-02 intake: done-when: a service worker serves leaderboard and squads from cache offline; the auction screen requires connectivity; installability stays intact.
- 2026-12-09 plan: quick.md written (quick lane, AC-1..AC-5, T-1..T-5); design refs Room offline, squad, lobbyOffline; awaiting g2
- 2026-12-09 plan: g2 approved by Shanerex; phase build
- 2026-12-09 build: T-1..T-4 done (web/public/sw.js, offline.html, src/pwa/saved.ts, offline-banner, signOut clears); web npm test 801 green, lint green
- 2026-12-09 build: T-5 done: web/e2e/pwa-offline.spec.ts 4 green (standings and squads offline by reload and new tab, uncached page and auction fallback, sign-out clears, installability); pairs in web/test-results/pwa-offline at 390 and 1440
- 2026-12-09 build: make test and make lint green; phase verify
- 2026-12-09 build: note: pwa-offline.spec.ts runs against `next build && next start` (E2E_WEB): the Next dev client never hydrates a page served from cache with the network gone
- 2026-12-09 build: deferred to a later spec: `next build` fails type check on web/e2e/lot-stats.spec.ts(56,89) (not this feature; built with e2e excluded from tsconfig temporarily, restored)
- 2026-12-09 fix-loop-1: CR-1,2,5,8,9,10 in sw.js (page save on request via pu-save-page, store off the response path with waitUntil, open-then-check-then-put with post-put delete, requester by request.referrer, capped pu-assets-v1 cache with no opaque answers, offline page re-fetched on activate and online page loads); sw.test.ts 56 green, new tests fail on old sw.js
- 2026-12-09 fix-loop-1: CR-3,4,6,7: API reads (room, members, pool, auction, scoring) kept only for standings/squads referrers, /api/rooms/packs excluded; SeasonFrame `saveable` opt-in (standings only) for the offline banner; useSavedPage resets saved-at on mount and unmount and asks the worker to save the page; saved data cleared on verifyCode, verifyLink, /auth/continue and a 401 from /api/me; clearSavedData falls back to serviceWorker.ready
- 2026-12-09 fix-loop-1: fixed typing of STATES in web/e2e/lot-stats.spec.ts (the pre-existing next build type error); next build now passes with e2e in tsconfig
- 2026-12-09 fix-loop-1: web npm test 833 green, lint green; pwa-offline e2e 6/6 against next build + next start (new: arrive by nav link then offline reload; squads to auction by nav link then offline); the nav-link auction test also passes on old sw.js in Chromium (client.url followed pushState there), kept as a guard
- 2026-12-09 fix-loop-2: CR-11 (client skips pageClock.observe on x-pu-saved-at; sw stamped() drops Date), CR-12 (crossOrigin="anonymous" on the icon font stylesheet link), CR-13 (trim keeps the /_next/static files that saved pages reference, found by scanning the saved pages), CR-14 (signOut clears again after the POST, finally), CR-15 (sw forgets a saved read on 404), CR-16 (saved state per read: latest answer per url, banner while any read of the load is from the copy; reset at load start), CR-17 (pu-save-page only when the browser did not load the url itself), CR-18 (continue-redirect awaits clearSavedData before router.replace); new tests fail on old code
- 2026-12-09 verify: fix loop 2 CR-11..CR-18: web npm test 846 green, lint green, next build green; pwa-offline e2e 6/6 against next build + next start with server native (E2E_MOCKS set); pair shots 390 and 1440 copied to specs/2026-11-02-15-pwa-offline/shots/
- 2026-12-09 fix-loop-2: note: CR-16 as asked (any live read cannot clear the banner) would have broken the back-online recovery in the e2e; kept per-read tracking so the banner ends once every read is live again
- 2026-12-09 verify: human kept the auction-state read cached for standings/squads requesters only (AC-2 deviation approved by Shanerex: squads needs it; the auction screen never gets a saved copy)
- 2026-12-09 verify: offline fallback page drawn as App Screens 11a (Home offlinePage), approved by Shanerex; offline.html rebuilt to it (card radius 28 + shadow, 72px icon, 24px title); system font fallback because the hashed next/font files can't be referenced from a static page; shots in specs/2026-11-02-15-pwa-offline/shots/
- 2026-12-09 fix-loop-3: CR-25: quick.md Design refs line gains Home `offlinePage` (App Screens 11a); reference fix only, quick.md stays status final
- 2026-12-09 fix-loop-3: CR-26: the lot-stats.spec.ts typing fix (logged above as "deferred to a later spec" without an id) was fixed in this spec in fix loop 1 at the orchestrator's direction because it blocked next build (and so this spec's production-build e2e and deploy); reported to the human, not separately approved
- 2026-12-09 fix-loop-3: CR-19 (useSavedPage asks the worker to save the page unless a controller exists and the browser loaded the url; no controller: through serviceWorker.ready), CR-20 (sw: a saved page's navigation answered by a redirect or opaqueredirect clears pu-data), CR-21 (getAuction(id, "live") refuses an answer with x-pu-saved-at; useLive uses it; only the squads fallback poll may show the copy), CR-22 (squads marks the auction read live again when the live snapshot is the state on screen, so the reconnecting note stays), CR-23 (sw: 500/502/503/504 on a page or api read falls back to a saved copy if there is one, else passes through), CR-24 (load generation bumped by useSavedPage mount and unmount; noteRead ignores reads started in an earlier load); new tests fail on old code
- 2026-12-09 verify: fix loop 3 CR-19..CR-26: web npm test 861 green, lint green, next build green; pwa-offline e2e 6/6 against next build + next start with server native; banner screens unchanged so shots/pair-*.png not refreshed
- 2026-12-09 fix-loop-4: CR-27 (useSavedPage re-runs the page's /api reads on controllerchange so the worker stores them; savePage also stores the /_next/static files its HTML names and the fonts its stylesheets name; new e2e: first visit then offline with no reload under the worker), CR-28 (useFallbackState clears `fetched` when the feed is up again), CR-29 (reads ordered by start sequence; an older answer landing late is ignored), CR-30 (the fallback poll's headers go to its caller via getAuction(id,"poll",cb); squads notes the auction read only for what it shows, so no 5s banner flicker), CR-31 (sw clears pu-data only when a redirect leads to /sign-in: Location/response.url, opaque redirects probed; PAGE without optional trailing slash), CR-32 (squads takes the franchise from window.location after hydration, not the copy's), CR-33 (offline.html dark --brand oklch(0.66 0.18 38), button ink from --on-brand token = mock #fffaf6; README has no on-brand token); new tests fail on old code
- 2026-12-09 verify: fix loop 4 CR-27..CR-33: web npm test 877 green, lint green, next build green; pwa-offline e2e 7/7 against next build + next start with server native (jar, Postgres in Docker); note: Chromium's HTTP cache serves immutable /_next/static offline, so the first-visit e2e cannot tell the worker's static-file saving apart (covered by sw.test.ts); servers stopped
