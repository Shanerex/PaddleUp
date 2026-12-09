tags: [pwa, service-worker, offline, privacy]
The service worker is network first with an allow-list: only standings and squads pages and the `/api` GETs they make (by request.referrer) are saved; nothing else is ever read from cache.
Saved data is per device, so it is cleared at every session edge: sign-out (before and after the POST), sign-in, `/api/me` 401 and a redirect to sign-in; 401/403/404 forget the entry.
The live auction feed refuses a saved copy (`x-pu-saved-at`) so the server stays the only authority; the squads fallback poll may show it (AC-2 deviation approved 2026-12-09).
Why: offline reads for a flaky phone without stale state leaking into the auction or to the next user of the device.
Rejected: cache-first and caching every GET (stale room/pool state on screens that write, cross-user leaks).
