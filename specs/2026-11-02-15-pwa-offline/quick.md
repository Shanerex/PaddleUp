---
status: final
---
# Quick: 2026-11-02-15-pwa-offline

## Change
FR-111: the service worker (`web/public/sw.js`, today install-only) caches the standings and squads
pages and the `/api` GET reads they use, so a member who opened them online can reopen them offline.
Offline they show the Room `offline` banner (cloud_off, "You're offline.", saved-at time in local
time). The auction keeps needing a connection and keeps its reconnecting state; nothing auction, POST
or auth is cached. Design refs: App Screens Room `offline` (standings + banner), `squad`, `lobbyOffline`, Home `offlinePage` (11a).

## Acceptance criteria
- AC-1: Online, visiting standings or squads stores the page and its `/api` GET responses; offline, reopening the same URL (reload or new tab) renders it from cache with the offline banner and the saved-at time.
- AC-2: Network first: online always gets fresh data and refreshes the cache; the cache is used only when the network fails. Non-GET, `/api/me`, auth, `/api/ws/**` and auction endpoints never hit the cache.
- AC-3: Offline, a page never cached (or any other room page) shows a plain "You're offline" fallback, not the browser error page; the auction page shows its existing reconnecting state.
- AC-4: Sign-out clears the cache, so the next user on the device never sees the previous user's data.
- AC-5: Installability intact: manifest unchanged, a new sw version takes over and drops old caches; `make test` and `make lint` green.

## Tasks
- [x] T-1 (AC-1, AC-2): sw.js: versioned cache, network-first fetch handler with an allow-list (standings and squads pages, their `/api` GETs, Next static assets); unit tests for the routing rules.
- [x] T-2 (AC-3): offline fallback page precached; navigation that fails with no cache entry serves it.
- [x] T-3 (AC-1): saved-at time stored with each cached response; standings and squads show the `offline` banner from the mock when served from cache.
- [x] T-4 (AC-4, AC-5): sign-out posts a clear message to the sw (and deletes caches); activate drops old cache versions.
- [x] T-5 (AC-1, AC-2, AC-3, AC-4, AC-5): Playwright e2e with context.setOffline: standings and squads offline (reload and new tab), uncached page fallback, auction reconnecting, sign-out clears; 390 and 1440 beside the mock.
