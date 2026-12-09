---
status: final
---
# Review: 2026-11-02-15-pwa-offline

## QA
- AC-1 pass: standings and squads pages plus their `/api` GETs saved online (full load, in-app link, first visit before the worker controls the tab) and served offline with the Room `offline` banner and saved-at time; e2e 7/7 on a production build.
- AC-2 pass with an approved deviation: network first; non-GET, `/api/me`, auth, `/api/ws` never cached; the auction-state read is cached only for standings/squads requesters and the live feed refuses a saved copy (human-approved 2026-12-09).
- AC-3 pass: never-saved pages get the offline page built to App Screens 11a (Home `offlinePage`, approved 2026-12-09); auction keeps its reconnecting state.
- AC-4 pass: saved data cleared on sign-out (before and after the POST, generation-guarded), on sign-in, on `/api/me` 401, on a redirect to sign-in; 401/403/404 forget the entry.
- AC-5 pass: manifest unchanged; versioned caches dropped on activate; npm test 877, lint, next build green.
- T-1..T-5 done.
- /code-review rounds 1-4: CR-1..CR-33 fixed in fix loops 1-4 (loops 3 and 4 human-approved), each with a test. Final round was QA only, by human choice.
- Notes (non-blocking): CR-27 static-file saving is proven by sw.test.ts, not e2e (Chromium HTTP cache masks it); the middleware matcher change for offline.html is covered by e2e only; the 390 season screens lack the mock's bottom tab bar (pre-existing, not this branch); offline.html uses the system font.

## Security
Not run, quick lane.

## Verdict
pass. No blocking items.
