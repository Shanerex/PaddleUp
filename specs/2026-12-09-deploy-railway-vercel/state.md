---
feature: 2026-12-09-deploy-railway-vercel
phase: build
status: blocked
g1: none
g2: approved:Shanerex:2026-12-11
g3: none
bump: none
next: human provisions Fly app+FLY_API_TOKEN, Supabase DB URL/user/password, Google OAuth client id/secret, Vercel project (API_BASE_URL, NEXT_PUBLIC_WS_URL), then T-6 prod check
---
# State: 2026-12-09-deploy-railway-vercel

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-12-09 intake: feature created
- 2026-12-09 intake: host re-decided after interview: Fly auto-stop + Vercel + Supabase; quick.md drafted
- 2026-12-11 plan: g2 approved by Shanerex; quick.md final; phase build
- 2026-12-11 build: T-1..T-5 done, make lint + make test green; forward-headers-strategy kept none (framework strips X-Forwarded-For, breaking the throttle); fixed stale e2e/upcoming.spec.ts seedRoom args that failed next build; T-6 blocked on human provisioning
