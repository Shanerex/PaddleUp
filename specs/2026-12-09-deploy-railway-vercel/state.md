---
feature: 2026-12-09-deploy-railway-vercel
phase: build
status: approved
g1: none
g2: approved:Shanerex:2026-12-11
g3: none
bump: none
next: finish T-6 (X-Forwarded-For hop count), then verify (qa) and merge; the bid speed work is in 2026-12-16-auction-fast-path
---
# State: 2026-12-09-deploy-railway-vercel

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-12-09 intake: feature created
- 2026-12-09 intake: host re-decided after interview: Fly auto-stop + Vercel + Supabase; quick.md drafted
- 2026-12-11 plan: g2 approved by Shanerex; quick.md final; phase build
- 2026-12-11 build: T-1..T-5 done, make lint + make test green; forward-headers-strategy kept none (framework strips X-Forwarded-For, breaking the throttle); fixed stale e2e/upcoming.spec.ts seedRoom args that failed next build; T-6 blocked on human provisioning
- 2026-12-15 build: Vercel main build failed on stale upcoming.spec.ts; deploy work committed (b280b17) and branch pushed for a preview build; Fly secrets, Google client and web URL still pending
- 2026-12-15 build: first fly deploy (1 machine, sin) up; deploy flagged failed on 60s grace (first boot ran all migrations), grace_period raised to 120s. Prod check: Google sign-in, room, second-account join, demo dataset v1 import + pool load, scheduled auction LIVE, bid accepted, new tab restores live lot; no server errors. Open: X-Forwarded-For hop count not measured; manager-2 bidding not seen by agent
- 2026-12-15 build: found in prod, outside frozen scope: email magic-link sign-in shown (plan says Google-only); springdoc /v3/api-docs and /swagger-ui public; one transient 502 right after a wake
- 2026-12-16 build: prod bids took about 1-4 s. Fly metrics for the 2026-12-15 14:38-15:20 UTC test: server p50 0.35-0.88 s, p95 1.0-4.4 s, no CPU throttling. Causes: the Supabase project is in Tokyo (db host AAAA 2406:da14::/35 = ap-northeast-1; spec says Singapore), about 70 ms per round trip and about 13 per bid; `/api` entered Fly at fra (336 of 343 requests, edge p50 0.9 s), so Vercel's function region is Frankfurt. Fix under T-6 (owner approved, no code): new Supabase project in ap-southeast-1 (prod data not kept), Vercel Function Region sin1, same single Fly machine in sin. README Deploy and the decision record now carry the co-location rule. Bid-path DB trims only if after-move numbers miss NFR-2. Group 2/3 speed work goes to new specs seeded after this merges (2026-12-16-auction-fast-path, 2026-12-16-page-load-speed)
- 2026-12-16 build: new Supabase project live (db host AAAA in 2406:da18::/35 = ap-southeast-1); Fly v3 on the same single sin machine applied all 17 migrations to the empty schema in 0.7 s; demo dataset v1 (71 players, 0 skipped) imported at /admin/import. A curl to /api/me from India still entered Fly at fra (x-vercel-id bom1, no function region in the id); check after the Vercel sin1 redeploy
- 2026-12-16 build: after-move checks. Pass: DB in ap-southeast-1; Fly app p50 36 ms, p95 130 ms over 30 min including the owner's test (was 0.35-0.88 s / 1.0-4.4 s), no CPU throttling; pages render in sin1 (x-vercel-id bom1::sin1). Fail: `/api` still enters Fly at fra (405 of 409 edge requests, edge p50 355 ms): the rewrite is proxied from Vercel's bom1 edge (x-vercel-id bom1:: with no function region), not the function region, and the middleware session check takes the same path; a direct connection to fly.dev from the owner's ISP entered at jnb (TCP connect 340 ms, ttfb 1.8 s), and the auction WebSocket goes that way. Owner test: bids 550-700 ms; curl /api/me through Vercel ttfb 0.56-0.67 s. NFR-2 is missed on the network path, not the server, so approach B (under 30 ms to gain) is dropped. README and the decision record corrected. Next: the owner picks the network fix
- 2026-12-16 build: probe (throwaway branch probe/fly-entry, preview only, owner OK for RX_SHARED_OK=1): a Vercel function in sin1 enters Fly at cdg (8 of 8), 550-650 ms per warm call; from the browser the function path took median 768 ms against 461 ms for the /api rewrite (fra). Fly's anycast takes traffic from India and Singapore to fra, cdg or jnb, so a sin1 proxy is worse and is dropped. Next: the owner picks between Fly in fra (with the DB in Frankfurt) and a host with an Indian or Singapore address
- 2026-12-16 build: owner decision: no route fix for now (a Singapore VM, a Cloudflare Tunnel and Fly + DB in Frankfurt all declined after a re-check: Fly picks the entry edge from each player's ISP, not the machine region; the owner's ISP enters at jnb on IPv4 and IPv6, and the /api rewrite enters at fra at 450-700 ms per warm request). Prod stays in sin. The bid speed work goes to the quick spec 2026-12-16-auction-fast-path, a code-only change (apply the bid answer before the broadcast)
- 2026-12-17 build: uncommitted post-merge work landed (README co-location rule and setup checks, fly.toml grace_period 120s, this log); the co-location note moved from an edit of 2026-12-09-fly-auto-stop-single-machine.md to the new decision 2026-12-16-colocate-server-db-function-region.md (knowledge files are never edited); obsolete "deployment state" stash dropped. Still open: T-6 X-Forwarded-For hop count, verify, close; prod finds above (magic-link sign-in shown, public springdoc) unscheduled
