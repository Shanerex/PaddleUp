---
status: final
---
# Quick: 2026-12-09-deploy-railway-vercel

## Change
Deploy P0 for friend groups at about $1/month: the server on Fly.io (region sin, one 1 GB auto-stop machine), the web on
Vercel Hobby (same-origin /api rewrite, WebSocket direct to Fly with a ticket), and Postgres on Supabase free (Singapore,
direct or session-pooler connection). The id keeps "railway" by the user's choice. Options and constraints:
~/.claude/plans/okay-now-that-p0-noble-platypus-*.md (copied into the decision record at close).

## Acceptance criteria
- AC-1: `docker build -f server/Dockerfile .` yields an image that boots on `PORT`, loads packs from the bundled `packs/`, and returns UP on health.
- AC-2: fly.toml pins region sin, 1 GB, auto-stop with min 0, and at most one machine, with a health check on the actuator endpoint.
- AC-3: CI runs make lint and make test on every PR and on main; a push to main deploys to Fly only after CI passes.
- AC-4: The web builds on Vercel with API_BASE_URL and NEXT_PUBLIC_WS_URL; Next is 16.5.1.
- AC-5: In production: Google sign-in, create a room, join in a second browser, and a live auction with bids run with no errors; reopening the tab restores state.
- AC-6: The README has a Deploy section (one-time setup, secrets, Supabase-paused runbook); a decision record is written.

## Tasks
- [x] T-1 (AC-1): Multi-stage server/Dockerfile (Java 21 JRE, packs/, PADDLEUP_PACKS_DIR, MaxRAMPercentage); server.port from PORT; forward-headers-strategy.
- [x] T-2 (AC-2): fly.toml at the repo root; document `fly launch --no-deploy`, `fly secrets set` and `--ha=false`.
- [x] T-3 (AC-3): .github/workflows/ci.yml and deploy-server.yml (flyctl deploy --remote-only, FLY_API_TOKEN).
- [x] T-4 (AC-4): Bump next and eslint-config-next to 16.5.1; check the rewrite and WebSocket URL env usage in the build.
- [x] T-5 (AC-6): README Deploy section and runbook; decision record 2026-12-09-fly-auto-stop-single-machine.
- [ ] T-6 (AC-5): The user provisions Fly, Supabase, Vercel and the Google OAuth client; after the first deploy, verify the prod flow with Playwright and the X-Forwarded-For hop count.
