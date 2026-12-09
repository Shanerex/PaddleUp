---
feature: 2026-11-02-15-pwa-offline
phase: done
status: approved
g1: none
g2: approved:Shanerex:2026-12-09
g3: none
bump: minor
next: open a PR; a human merges
---
# State: 2026-11-02-15-pwa-offline

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-11-02..2026-12-09 summary: intake FR-111 (web; deps 07, 14); quick.md AC-1..AC-5, T-1..T-5, g2 approved by Shanerex 2026-12-09; build: sw.js network first with allow-list, offline.html, src/pwa/saved.ts, offline banner, signOut clears; e2e needs `next build && next start` (Next dev client never hydrates a cached page offline); make test and make lint green.
- 2026-12-09 verify summary: /code-review rounds 1-2 fixed in fix loops 1-2 (CR-1..CR-18: in-app arrival saved, background store, referrer-scoped API reads, banner opt-in, sign-out race, clear on sign-in and 401, clock skew, CORS icon font, trim keeps saved pages' chunks, 404 forgets, per-read banner); web/e2e/lot-stats.spec.ts typing fix landed here because it blocked next build (orchestrator's call, reported to the human, not separately approved); CR-16 kept per-read tracking so the banner ends once every read is live.
- 2026-12-09 verify: human kept the auction-state read cached for standings/squads requesters only (AC-2 deviation approved by Shanerex: squads needs it; the auction screen never gets a saved copy)
- 2026-12-09 verify: offline fallback page drawn as App Screens 11a (Home offlinePage), approved by Shanerex; offline.html rebuilt to it (card radius 28 + shadow, 72px icon, 24px title); system font fallback because the hashed next/font files can't be referenced from a static page; shots in specs/2026-11-02-15-pwa-offline/shots/
- 2026-12-09 fix-loop-3: CR-25: quick.md Design refs line gains Home `offlinePage` (App Screens 11a); reference fix only, quick.md stays status final
- 2026-12-09 fix-loop-3: CR-26: the lot-stats.spec.ts typing fix (logged above as "deferred to a later spec" without an id) was fixed in this spec in fix loop 1 at the orchestrator's direction because it blocked next build (and so this spec's production-build e2e and deploy); reported to the human, not separately approved
- 2026-12-09 fix-loop-3: CR-19 (useSavedPage asks the worker to save the page unless a controller exists and the browser loaded the url; no controller: through serviceWorker.ready), CR-20 (sw: a saved page's navigation answered by a redirect or opaqueredirect clears pu-data), CR-21 (getAuction(id, "live") refuses an answer with x-pu-saved-at; useLive uses it; only the squads fallback poll may show the copy), CR-22 (squads marks the auction read live again when the live snapshot is the state on screen, so the reconnecting note stays), CR-23 (sw: 500/502/503/504 on a page or api read falls back to a saved copy if there is one, else passes through), CR-24 (load generation bumped by useSavedPage mount and unmount; noteRead ignores reads started in an earlier load); new tests fail on old code
- 2026-12-09 verify: fix loop 3 CR-19..CR-26: web npm test 861 green, lint green, next build green; pwa-offline e2e 6/6 against next build + next start with server native; banner screens unchanged so shots/pair-*.png not refreshed
- 2026-12-09 fix-loop-4: CR-27 (useSavedPage re-runs the page's /api reads on controllerchange so the worker stores them; savePage also stores the /_next/static files its HTML names and the fonts its stylesheets name; new e2e: first visit then offline with no reload under the worker), CR-28 (useFallbackState clears `fetched` when the feed is up again), CR-29 (reads ordered by start sequence; an older answer landing late is ignored), CR-30 (the fallback poll's headers go to its caller via getAuction(id,"poll",cb); squads notes the auction read only for what it shows, so no 5s banner flicker), CR-31 (sw clears pu-data only when a redirect leads to /sign-in: Location/response.url, opaque redirects probed; PAGE without optional trailing slash), CR-32 (squads takes the franchise from window.location after hydration, not the copy's), CR-33 (offline.html dark --brand oklch(0.66 0.18 38), button ink from --on-brand token = mock #fffaf6; README has no on-brand token); new tests fail on old code
- 2026-12-09 verify: fix loop 4 CR-27..CR-33: web npm test 877 green, lint green, next build green; pwa-offline e2e 7/7 against next build + next start with server native (jar, Postgres in Docker); note: Chromium's HTTP cache serves immutable /_next/static offline, so the first-visit e2e cannot tell the worker's static-file saving apart (covered by sw.test.ts); servers stopped
- 2026-12-09 verify: final rx:qa pass after fix loop 4 (CR-27..CR-33); review.md final; awaiting bump
- 2026-12-09 verify: human chose bump minor; phase close
- 2026-12-09 close: decision 2026-12-09-offline-cache-network-first-allow-list, learning 2026-12-09-offline-e2e-needs-production-build; check-agnostic comment fix in saved.ts; rx-check done green; phase done
