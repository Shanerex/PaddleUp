# PaddleUp

Private, invite-only player auction plus season-long fantasy league for friend groups.
Product spec: `docs/PaddleUp_PRD.md`. UI source of truth: `docs/design/README.md`.

## Prerequisites

- Docker with Compose v2 (a running daemon; the server tests use Testcontainers)
- JDK 21 (the Maven wrapper `server/mvnw` downloads Maven itself)
- Node LTS and npm
- make

## Commands

Run from the repo root.

- `make dev` starts Postgres via `docker compose up -d --wait`, then the server (http://localhost:8080, health at `/actuator/health`) and the web app (http://localhost:3000) in parallel. Stop with Ctrl-C; `docker compose down` stops Postgres.
- `make test` runs the server `./mvnw -q verify` (JUnit 5 + Testcontainers), then the web tests (Vitest).
- `make lint` runs Spotless check on the server, ESLint on the web, and `scripts/check-agnostic.sh`, which fails if core code names a sport, role, stat or currency.

If port 5432 is taken, set `POSTGRES_PORT` for both compose and the server, for example `POSTGRES_PORT=5433 make dev`.

## Sign-in setup

Accounts sign in by emailed link or 6-digit code, or with Google. Sessions are server-side (Postgres) behind an HttpOnly `pu_session` cookie.

- Local dev: `make dev` loads `server/.env.local` if present (git-ignored; `KEY=value` lines for `SPRING_PROFILES_ACTIVE`, `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET` and other local settings). The profile falls back to `dev` when neither that file nor the shell sets it. The `dev` profile prints the sign-in link and code in the server log instead of sending email, and uses a non-Secure cookie. No Resend key is needed.
- Email (Resend), any other profile: set `RESEND_API_KEY` and optionally `RESEND_FROM` (a sender address on a domain verified in Resend).
- Google: create an OAuth client (type Web application) in Google Cloud and set `GOOGLE_CLIENT_ID` and `GOOGLE_CLIENT_SECRET` for the server. Add the redirect URI `<web base URL>/api/login/oauth2/code/google`, for example `http://localhost:3000/api/login/oauth2/code/google`. Only the `openid`, `email` and `profile` scopes are requested.
- `PADDLEUP_WEB_BASE_URL` (default `http://localhost:3000`) is the public web origin, used in emailed links and the Google redirect.
- The web app proxies `/api/*` to the server. Set `API_BASE_URL` (default `http://localhost:8080`) when building the web app; Next.js bakes rewrites in at build time.
- Sign-in rate limits (`paddleup.auth.throttle.*`, Postgres-backed): 3 emails per address and 10 per client IP per 15 minutes; 5 wrong codes per email (across all its tokens) and 20 failures per client IP per hour; over the limit the server answers 429 with `Retry-After` and sends nothing. The client IP is read from `X-Forwarded-For` behind `PADDLEUP_TRUSTED_PROXY_HOPS` trusted proxies (default 2: Vercel rewrite + Fly proxy; the dev profile uses 0, the socket peer). Check the real header after deploying; a wrong count shares buckets between users but never lets a client choose its own address. A locked email answers 429 with `Retry-After` even for the right code; the emailed link still works because it is not email-throttled.
- API types: with the server running, `cd web && npm run gen:api` regenerates `web/src/api/generated.ts` from `/v3/api-docs` (set `OPENAPI_URL` if the server is not on port 8080). Commit the result.

## Dev test accounts

On a `dev` boot the server seeds four test accounts and one room, `Seed League` (cricket-t20, standard preset), in `setup` with four franchises. Sign in as `cara@paddleup.test` (Commissioner), `alex@`, `bea@` or `chen@` (managers, `@paddleup.test`). The sign-in code is printed in the server log. Cara can schedule the auction from the room. Seeding runs once: a later boot finds the room and skips. Turn off with `paddleup.dev-seed.enabled=false` in `application-dev.yml` or as a `--paddleup.dev-seed.enabled=false` argument. The room has no player pool, so go-live refuses until season data is loaded (see below).

## Season data (player pool)

Each Sport Pack has versioned season datasets. An app admin imports one at `/admin/import`; every room copies the latest version when it is created, and its Commissioner can edit that copy, reset it and reorder its sets until the auction goes live.

- Admins: set `PADDLEUP_ADMIN_EMAILS` to a comma-separated list of account emails (case-insensitive). The default is empty, which admits nobody; the import endpoints answer 403 and the page shows the "app admins only" screen. The `dev` profile needs it too, for example `PADDLEUP_ADMIN_EMAILS=you@example.com make dev`.
- File format: CSV with the header `name,country,role,tags,base_price,set,provider_id` (tags separated by `;`, `provider_id` optional), or JSON `{"players":[{"name":"...","country":"...","role":"...","tags":["..."],"base_price":20,"set":"...","provider_id":"..."}]}`. At most 1 MB and 2,000 rows. Row 1 is the first player, not the header.
- Rules per row: `role` and `tags` must be keys of the chosen pack; `base_price` is a whole number of the pack's smallest currency unit, above zero, at most every preset's purse and on its increment ladder; name, country and set are cleaned of markup and capped at 60, 40 and 40 characters; `provider_id` is up to 64 characters of letters, digits and `. : _ -`.
- Career stats (optional): the lot card shows each player's career record in one format, the first in the pack's `careerStats.formats` order that the player has. Add CSV columns `career.<format>.matches` and `career.<format>.<group>.<field>` (for example `career.ipl.batting.runs`), or a JSON `"career"` object nested the same way (`{"ipl":{"matches":41,"batting":{"runs":"1,412"}}}`); format, group and field ids are the pack's. The games-played column name is the pack's `careerStats.played.id` (`matches` in Cricket T20); the panel heading and games-played wording come from the pack's `heading` and `played.one`/`played.other` templates. Values are display text of at most 12 characters (letters, digits and `. , * / + -`, no spaces), games played a whole number (a JSON `41.0` counts as 41), and a format with games played needs at least one stat value; blank cells are left out. The `career.` prefix is matched in any case. A row naming a format, group or field the pack does not declare, a JSON `career` that is not an object, or a JSON value that is neither text nor a number is skipped and the report names the column. A pack without a `careerStats` block takes no career columns.
- Import is partial: valid rows become the next version (v1, v2, ...) and rejected rows are listed with row, field and problem. A file with no valid row creates no version and answers 422 with the report. Versions are immutable; existing room copies never change.
- Rooms without a copy (no season data when they were created) cannot start the auction. The Commissioner uses "Load season data" on the player pool screen once a version exists.

## Auction

The auction runs on one server instance: a single-writer runner per auction applies bids in arrival order and writes every event to an append-only log before it broadcasts. A restart rebuilds each unended auction from its log. Under `/api/rooms/{roomId}/auction` (members only; a non-member gets 404):

- `PUT /schedule` `{startsAt}` (Commissioner): schedule or, before go-live, reschedule a future UTC start. Refused (409 `not_ready`) without a big enough pool copy or enough franchises. The auction goes live at that instant with no request; if the room cannot start it logs one `start_refused`, stays scheduled and waits for a reschedule. Pool, set-order and config writes return 409 from go-live.
- `GET /` full state with `serverNow`, deadline, purses, squads, `lastSeq` and who is connected; `GET /events?after=N&limit=` the log from seq N+1.
- `POST /bids` `{intentId, lot, amount}` and `POST /passes` `{intentId, lot}`. The amount must be the base price, then the current bid plus the step of the ladder band. A rule rejection answers 200 `{outcome: "rejected", reason}` with reason `not_a_franchise`, `leader`, `passed`, `purse`, `outbid` or `lot_closed`; a wrong phase answers 409 `not_live`, `no_open_lot` or `ended`. Resending an `intentId` returns the first answer. Bids are irrevocable: there is no cancel or undo route.
- `GET /summary` (any member; 409 `not_ended` before the auction has ended): when it closed, lot, sold and unsold totals, and per franchise its squad size, spend, purse left and unmet minimums (`squadShort` and `roleNeeds`, role ids from the pack). A franchise is `open` while a minimum is unmet and unresolved, `waived` once the Commissioner waived it, else `none`; an open flag lists the unsold players who fill the gap (`fixes`), each with `blocked` (`purse`, `squad_full` or `quota`) when the franchise cannot take him. The Commissioner fixes a flag with `POST /summary/assignments` `{intentId, franchiseId, lot}` (an unsold player at base price) or `POST /summary/waivers` `{intentId, franchiseId, reason}` (reason cleaned and capped at 140). Both are logged as `flag_assigned` and `flag_waived` before they are broadcast, replay on restart and show under Admin in the audit log; a manager gets 403, and a stale or repeated request answers 200 `rejected` (`not_flagged`, `not_unsold`, `not_fit`, `purse`, `squad_full`, `quota`, `reason_required`, `reason_too_long`) with nothing written.
- Timers come from room config: one `lotSeconds` (5 to 30, 10 by default) is the opening clock and the reset after every bid, and `gapSeconds` (5 by default) is the gap between lots; clients never send a time. After go-live the Commissioner changes the lot timer with `POST /controls` `{action: "lot_timer", seconds}` (400 outside 5 to 30 or for a non-integer, 403 for a manager, `rejected: unchanged` for the value in force); the change is logged as `lot_timer_changed` and starts with the next lot to open, and `GET /` reports `config.lotSeconds` (in force), `config.openLotSeconds` (the open lot's) and `config.nextLotNo`. `paddleup.auction.tick` (default `100ms`, `0` turns it off) is the clock step and `paddleup.auction.recovery` rebuilds auctions on boot.
- STOMP at `/api/ws` carries broadcasts only: subscribe to `/topic/auctions/{roomId}` for events (each has a gap-free `seq`; on a jump refetch `GET /events?after=<last seq>` or `GET /`) and `/topic/auctions/{roomId}/presence` for connected franchises. Two connection modes, one auth check: same origin through the `/api` rewrite with the session cookie, or directly to the server origin with a ticket (`POST .../auction/ticket`, single use, 30 s) in a `ticket` CONNECT header. Sending a frame is refused.

## Provider ingestion (match stats)

A nightly job and an on-demand trigger pull completed matches through the pack's data adapter, map players, store provider stats once per dataset and rescore every room on it. Manual entry (above) stays the fallback and its values always win. The provider is free-tier only; the choice and its quota arithmetic are in `docs/knowledge/decisions/2026-11-24-free-cricket-data-provider.md`.

- Off by default: `paddleup.ingestion.enabled` is `false`, so the nightly job is not scheduled and every trigger is refused (409 `ingestion_disabled`, after the caller's auth checks, before any run row, budget or provider call). Run history, alerts and the admin map/dismiss routes still work, and manual entry is unaffected. Turn it on with env `PADDLEUP_INGESTION_ENABLED=true`.
- Scope: only matches already in the dataset (`scoring_matches`) are ingested. A pack without an `adapterKey` is manual-entry-only and a trigger for it is refused (409 `no_provider`).
- Triggers: the nightly cron, a Commissioner (`POST /api/rooms/{roomId}/ingestion/runs` `{matchId}`) or an app admin (`POST /api/admin/ingestion/runs` `{datasetId, matchIds?}`). A run answers 202 and executes in the background. One run per dataset at a time (409 `run_active` names it); a refusal is 429 `cooldown`, `room_budget` or `daily_budget` with `retryAt`. Runs and alerts are read, mapped and dismissed under `/api/admin/ingestion` (app admins only).
- Config (all under `paddleup.ingestion`, or the same names as env, e.g. `PADDLEUP_INGESTION_NIGHTLY_CRON`): `enabled` (default `false`), `nightly-cron` (default `0 30 2 * * *`, UTC; `-` turns the job off), `refetch-days` 7, `nightly-attempts` 5 (looks a nightly run gives a not-completed or failed match; a Commissioner or admin run is not limited), `commissioner-cooldown` 15m, `room-daily-calls` 10, `fetch-reuse` 15m (0 turns reuse off), `daily-calls` 100 with `nightly-reserve` 40, `run-call-cap` 30, `retries` 3, `backoff` `1s,2s,4s`.
- Known gap: the provider's `match_scorecard` lists only players who batted, bowled or fielded in it, so a playing-XI member who did none of these gets no line and no in-playing-xi point; enter it by hand (manual entry). in-playing-xi is set only for a player seen in a batting or bowling row: a player seen only in the catching list (it also names substitute fielders) keeps the catches but gets no in-playing-xi, and manual entry fills it. Squad data would need a second provider call per match and is deferred to a follow-up spec.
- Keys: the provider key is read from the environment only (`PADDLEUP_ADAPTERS_CRICKETDATA_API_KEY`, i.e. `paddleup.adapters.cricketdata.api-key`; `PADDLEUP_ADAPTERS_CRICKETDATA_BASE_URL` overrides the API root; application.yml names no provider, so core config stays agnostic) and is never logged or committed. Without a key every provider call is refused (not retried) and no request is made, so manual entry carries the season. `make lint` runs `scripts/check-secrets.sh` to catch a committed key.
- Daily quota: when the provider answers that the day's hits are gone (`hits`/`limit` in its reason) the run stops at once. That answer is not retried, no further call is made, the matches the run did not reach are listed as not fetched and use up no nightly attempt, and the next run tries them again. A transient 429, 5xx or timeout is still retried with backoff.
- Fixtures: `make test` never calls the provider. The adapter is tested on responses recorded once by `CRICKETDATA_API_KEY=<your free key> ./scripts/record-provider-fixtures.sh`, which saves them under `server/src/test/resources/adapters/cricketdata/` with the key and account fields stripped and refuses to save if the key text remains. It costs 3 of the day's 100 free hits. `rate-limited.json` and `malformed-body.json` beside them are hand-made.

## Standings and match results

Every season screen is built at read time from the stored points rows (`scoring_points`) and the auction's owners, so nothing is aggregated or cached: a recompute, a manual save or clear, or a rule edit shows on the next read, and no provider is called (standings work with ingestion off). A match counts once it has stored rows. A franchise total is the sum of its squad's rows; a pool player nobody owns counts for nobody. Equal totals share a rank (1, 1, 3) and list by franchise name. All routes are read-only, under `/api/rooms/{roomId}/scoring` (any member reads, a Commissioner without a franchise included; a non-member gets 404):

- `GET /standings` every franchise with `rank`, `total`, `last`, `trend` (its last 6 scored matches, oldest first) and `movement` (rank before the latest scored match minus the rank now; null until two matches are scored). With no stored points every franchise is on 0 at rank 1; the web app shows its Standings tab only once `matchesScored` is above 0.
- `GET /results` the scored matches newest first, each with its number, label, start, source chip and the caller's franchise points and rank (null without a franchise); `GET /results/{matchId}` one match: every franchise's points best first with how many of its players scored, and the caller's players (404 `unknown_match`).
- `GET /players` season points per player with a stored row; `GET /players/{poolPlayerId}/matches` that player's scored matches newest first with the season total (404 `unknown_player`).
- `GET /results/{matchId}/players/{poolPlayerId}` one player in one match: the rule lines, their total and the source chip; a player with no stored row has a null total and no lines.
- The drill-down is standings > franchise squad > player's matches > breakdown, and each number is the sum of the next hop's numbers. Labels, roles and stats come from the room's pack, and amounts use the pack's currency and unit.

## Deploy

Server on Fly.io (one auto-stop machine, region `sin`), web on Vercel, Postgres on Supabase (Singapore). About $1 a month idle. The server must run as exactly one machine (`docs/knowledge/decisions/2026-11-08-auction-single-writer-runner.md`). Rationale: `docs/knowledge/decisions/2026-12-09-fly-auto-stop-single-machine.md`.

Keep the server, the database and the Vercel function region in one region (Singapore). Each bid makes about a dozen sequential database calls, so a database on another continent adds seconds to every bid. The `/api` rewrite and the middleware do not run in the function region: Vercel proxies them from the visitor's nearest edge (Mumbai for players in India), and from there Fly's anycast address is entered at Frankfurt, which adds about 0.4 s to every `/api` call (measured 2026-12-16).

One-time setup, in this order:

1. Supabase: create a project in `ap-southeast-1` (shown as Southeast Asia, Singapore) and check the region before you continue: Tokyo (`ap-northeast-1`) puts about 70 ms on every database call. To confirm an existing project, `dig AAAA db.<ref>.supabase.co` and look the address up in AWS's `ip-ranges.json`. Take the **direct connection** (`db.<ref>.supabase.co:5432`, IPv6; Fly has IPv6 egress) or else the **session pooler** (port 5432, user `postgres.<ref>`). Never the transaction pooler (port 6543): Flyway and Spring Session need session semantics. Flyway migrates on boot. Only plain Postgres is used.
2. Fly: `fly launch --no-deploy --copy-config --name <app>` (keeps `fly.toml`; set `app` there to the name you chose). Then `fly secrets set DATASOURCE_URL='jdbc:postgresql://<host>:5432/postgres?sslmode=require' DATASOURCE_USER=... DATASOURCE_PASSWORD=... GOOGLE_CLIENT_ID=... GOOGLE_CLIENT_SECRET=... PADDLEUP_WEB_BASE_URL=https://<project>.vercel.app PADDLEUP_ADMIN_EMAILS=you@example.com`. Secrets are never committed. Deploy once with `fly deploy --ha=false` and confirm `fly scale count 1` and `fly status` show a single machine.
3. Google: add the redirect URI `https://<project>.vercel.app/api/login/oauth2/code/google` to the OAuth client. The redirect goes through the Vercel rewrite.
4. Vercel: import the repo with root directory `web/`. Set `API_BASE_URL=https://<app>.fly.dev` and `NEXT_PUBLIC_WS_URL=wss://<app>.fly.dev/api/ws` for Production and Preview (both are read at build time; change them and redeploy). The WebSocket goes straight to Fly with the 30 s ticket because Vercel does not carry WebSocket upgrades. In Settings, Functions, set the Function Region to Singapore (`sin1`) and redeploy, so server-rendered pages run beside the server; a page's `x-vercel-id` response header then reads `<edge>::sin1::...`. An `/api` response's `fly-request-id` ends with the Fly region the request entered at.
5. GitHub: add the repository secret `FLY_API_TOKEN` (`fly tokens create deploy`).

Continuous deploy: `.github/workflows/ci.yml` runs `make lint` and `make test` on every PR and on main. `deploy-server.yml` runs `flyctl deploy --remote-only --ha=false` after CI succeeds on a push to main. Vercel deploys the web through its Git integration (previews on PRs).

Behaviour to know:

- The machine stops when idle and starts on the next request (10-20 s cold start). Open auction sockets keep it up (10 s heartbeats); a restart resumes the auction from the event log.
- `server.forward-headers-strategy` stays `none`: the sign-in throttle reads `X-Forwarded-For` itself and the other strategies consume the header. After the first deploy, send a request with a fake `X-Forwarded-For` through the Vercel URL and check that `PADDLEUP_TRUSTED_PROXY_HOPS` (default 2: Vercel, then Fly) picks the real client, not the fake entry.
- Ingestion stays off. A scheduled auction start fires once someone opens the lobby after the machine wakes.

Runbook, Supabase paused: a free project pauses after 7 idle days. Symptoms: `/actuator/health` is 503 or the app shows server errors. Fix: open the Supabase dashboard, restore the project (a few minutes), then `fly machine restart` if the server does not recover. Check health before each auction. A project paused for over 90 days may not restore, and the free tier has no downloadable backups.

## Layout

- `server/` Spring Boot modular monolith: modules `accounts`, `rooms`, `auction`, `scoring`, `packs`, `advisor` under `com.paddleup`, each split into `controller`, `service`, `repository`, `model`, `dto`, `exception`, `config` and `util` packages (see `docs/knowledge/architecture.md`)
- `specs/` rx feature specs; `docs/roadmap.md` lists them in build order
- `web/` Next.js + TypeScript installable PWA
- `packs/` versioned Sport Pack JSON (empty for now)
- `compose.yaml`, `Makefile`, `scripts/`
