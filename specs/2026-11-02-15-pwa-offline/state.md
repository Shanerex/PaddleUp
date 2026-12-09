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
