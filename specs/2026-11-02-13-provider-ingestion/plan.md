---
status: final
---
# Plan: 2026-11-02-13-provider-ingestion

## Approach
- Ingestion lives in scoring (it owns matches, provider stats and recompute). `IngestionService` sits in `scoring.service` beside `MatchStatsService`, so `putProviderStats` becomes package-private and has no REST route (R-10, AC-12).
- Provider code is a pack adapter bean in a new module-private zone `com.paddleup.packs.adapter.<key>`. Core calls only `packs.service.DataAdapter`. The zone is the only main-source place where a provider, sport or stat name may appear (R-1, R-2, R-3, AC-1).
- The nightly job and on-demand triggers build one `RunRequest` and run the same `IngestionRunner` path (R-4, AC-3). Each match is applied in its own transaction: diff against the stored values, write, then recompute every room on the dataset. A no-change diff writes nothing (R-8, R-9, AC-10, AC-11).
- One run per dataset is guarded by a partial unique index. Budgets and cooldowns are derived from the run records. Unmapped and invalid rows are held raw with alerts and never dropped (R-6, R-7, R-11, AC-7..AC-9, AC-13).
- A provider fetch is keyed by (adapter key, external match id), not by dataset. Any run reuses a recent fetch, so the same real match is fetched once even across dataset versions or back-to-back Commissioner runs (R-6, R-8, AC-10).
- Ingestion covers only matches already in `scoring_matches` (Q-1 A). The app is not live, so for now these come from the demo-world seed scripts. Admin fixture sync through `listFixtures` per dataset series is deferred to a follow-up spec.
- Server and REST only. No UI (out of scope); the web side only regenerates `api/generated.ts`.

## Options considered
- A (chosen): ingestion in scoring; Java adapters in `packs.adapter.<key>`, kept out of the agnostic scans by path. Stat mapping is plain, testable code. Cost: one new exempt zone to police.
- B: one generic, declarative HTTP and JSON-path adapter, with the provider mapping in pack JSON. No provider Java at all, but derived stats (duck, playing XI, wicket types) need a mini-language, and the mapping is hard to test.
- C: ingestion in packs, next to the adapters and datasets. `putProviderStats` would have to be public across modules, which defeats R-10. It also splits match state from scoring.

## Design
Packs (`com.paddleup.packs`):
- `dto.StatSheetDto` gains `completed` (boolean) and `completedAt` (Instant, nullable), with a back-compat constructor. `DataAdapter` keeps its three methods. Contract: exactly one provider call per method; `mapPlayerId` returns the canonical provider id that `season_players.provider_player_id` holds. A stat the provider lacks is omitted, never 0 (R-2).
- `exception.AdapterCallException(retryable, safeMessage)`: timeout, 5xx and 429 are retryable; 4xx is not. The message never holds the URL or the key.
- `adapter.<key>` (key from the decision record; default candidate cricketdata). It contains `<Key>Adapter`, `<Key>Properties` (`paddleup.adapters.<key>.base-url`, `api-key` from env only), `<Key>ScorecardMapper` (pure) and a RestClient with connect and read timeouts. The key is a query parameter that is redacted in every log and exception (R-14).
- `packs/cricket-t20.json`: add `"adapterKey": "<key>"` in place; the version stays 1.1.0 (Q-3 A, as spec 12 did).
- `SeasonDatasetService` adds `providerIndex(datasetId)`: a map from provider_player_id to season player id, one query.

Scoring (`com.paddleup.scoring`), migration `V<next>__provider_ingestion.sql` (additive only):
- `ingest_runs`: id, dataset_id, trigger nightly|on_demand, actor, room_id, started_at, ended_at, outcome running|ok|partial|failed|interrupted|refused, refusal, provider_calls, reused_fetches, a count per result, not_fetched text[]. There is a partial unique index on dataset_id where outcome='running' (R-7). A trigger blocks DELETE and TRUNCATE, and blocks UPDATE once the outcome is no longer 'running' (R-12).
- `ingest_run_matches`: run_id, match_id, result applied|unchanged|not_completed|failed|not_fetched|refused, held_rows, reused (boolean). Counts are derived from it, so they add up (AC-15).
- `ingest_match_state`: PK (dataset_id, match_id); status not_completed|applied|failed (X0, X2/X3, X4); completed_at; last_run_id; attempts.
- `ingest_fetches`: PK (adapter_key, external_match_id). It holds the sheet as jsonb (capped at 256 KB, already in the pack stat schema), completed, completed_at, fetched_at and run_id. It is upserted after every successful provider call. It is a cache, not a log: no trigger, and holding no key is enforced by the adapter's redaction.
- `ingest_player_maps`: PK (dataset_id, provider_player_id), season_player_id, mapped_by, mapped_at. `season_players` is immutable, so admin-resolved maps live here.
- `ingest_held_rows`: PK (dataset_id, match_id, provider_player_id), raw jsonb (capped at 16 KB), reason, field, alert_id. It is upserted on refetch.
- `ingest_alerts`: id, dataset_id, kind unmapped|invalid_row, provider_player_id, match_id, reason, status open|mapped|dismissed, plus resolver and time. A unique index on (dataset_id, provider_player_id) where kind='unmapped' guarantees one alert ever, even after dismissal (R-11, AC-13).
- `config.IngestionProperties` (`paddleup.ingestion.*`; Q-4 A, all configuration defaults):
  - nightly-cron `0 30 2 * * *` UTC ("-" turns it off in tests), refetch-days 7.
  - commissioner-cooldown 15m, room-daily-calls 10, fetch-reuse 15m.
  - daily-calls 100, of which nightly-reserve 40; run-call-cap 30.
  - retries 3, backoff 1s, 2s, 4s.
- `service.IngestionService`:
  - `triggerNightly()`, `triggerForRoom(caller, roomId, matchId)` and `triggerAdmin(caller, datasetId, matchIds)` each insert the run row and return it, or a refused record (refusals are also recorded, AC-15).
  - Execution goes to a single-thread `IngestionExecutor` (a synchronous executor in tests).
  - On boot, rows still 'running' become interrupted (single instance, as for auctions) (AC-14).
- `service.IngestionRunner`: picks the due matches.
  - Nightly: started, not applied, or applied and completed within refetch-days.
  - On demand: the named matches at any age (R-4, AC-4).
  - `FetchSource`: if an `ingest_fetches` row for the match is younger than fetch-reuse, it is used and no provider call is made. A reuse costs no budget and is not counted against the run cap.
  - The call cap is min(run cap, global share, room share); matches past the cap are not_fetched and the run ends partial (AC-8).
  - The retry loop uses an injectable `Sleeper` (AC-14).
- `service.MatchApplier` (one `@Transactional` per match):
  1. Take `pg_advisory_xact_lock(dataset, match)`.
  2. Map each player: `ingest_player_maps` first, then `providerIndex`.
  3. Hold unmapped rows (R-11).
  4. Check each mapped line: pack schema vocabulary plus `StatValues.check`. A failing line is quarantined whole, with its field and reason, and raises one invalid_row alert (R-10).
  5. Diff against the stored provider values. If nothing changed: no write and no recompute (unchanged). Otherwise: `putProviderStats` (package-private), then `ScoringService.recompute` for every room on the dataset, rule rows locked in room-id order.
  6. A throw rolls back that match only (AC-10). Overrides are never touched, and `EffectiveStats` keeps manual-beats-provider (AC-11).
- `service.IngestionBudget`: before each call, counts today's UTC provider_calls from `ingest_runs` under a global advisory lock. Non-nightly runs may use at most daily-calls minus nightly-reserve. The cooldown and the per-room daily budget are keyed by room_id; admins are exempt from room limits. Refusals carry a `retryAt` (R-6, AC-7, AC-8).
- `service.AlertService`:
  - `map(admin, alertId, seasonPlayerId)`: stores the map, applies the held rows through `MatchApplier` and marks the alert mapped.
  - `dismiss(admin, alertId)`: marks it dismissed; the rows stay held.
  - Both are allowed during a run, serialised by the match lock (AC-13).
- Controllers (authz through `ScoringRoomPort` and `accounts.service.AdminAllowList`):
  - `IngestionRoomController`: `POST /api/rooms/{roomId}/ingestion/runs {matchId}` returns 202 with the run. Commissioner or admin; member 403, non-member 404, signed-out 401; a match outside the room's dataset gives 404 `unknown_match` with no provider call (AC-5, AC-6).
  - `IngestionAdminController` under `/api/admin/ingestion`: `POST runs {datasetId, matchIds?}`, `GET runs`, `GET runs/{id}` (with per-match results), `GET alerts?status`, `POST alerts/{id}/map {seasonPlayerId}`, `POST alerts/{id}/dismiss`. Non-admin 403.
  - Refusals: 409 `run_active {runId}`, 429 `cooldown|room_budget|daily_budget {retryAt}`. The `ScoringExceptionHandler` maps them.
- dtos: `IngestionRunDto`, `RunMatchResultDto`, `IngestionAlertDto`, `TriggerRunRequest`, `AdminTriggerRequest`, `MapAlertRequest`, `RunRefusalDto`.

Tests and gates:
- `scripts/record-provider-fixtures.sh` (Q-2 A): the human runs it once with their own free key from env. It saves the responses under `server/src/test/resources/adapters/<key>/` with the key and any account fields stripped, and it fails if the key text remains. It is never run by `make test`.
- `DataAdapterContractTest` (abstract) runs for the provider adapter on those recorded files (MockRestServiceServer, network off) and for the test-only stub football adapter (AC-1, AC-16).
- `CoreAgnosticTest` scans main sources outside `packs.adapter` for pack, stat, role and event ids and adapter keys and hosts; it has a self-test. `scripts/check-agnostic.sh` excludes `server/src/main/java/com/paddleup/packs/adapter/`.
- `scripts/check-secrets.sh` (run by lint) refuses a non-placeholder `api-key` or `apikey=` in tracked files. A log-capture test runs the adapter with a sentinel key (AC-16).
- `docs/knowledge/decisions/2026-11-24-free-cricket-data-provider.md` (AC-2).

## Architecture changes
Patch to docs/knowledge/architecture.md (human approves):
- Sport Packs, add: "Provider code lives only in module-private `packs.adapter.<key>` packages, the one main-source zone exempt from the agnostic scans. An adapter makes one provider call per `DataAdapter` method, omits a stat it cannot supply, and throws `AdapterCallException` (retryable or not). Keys come from env and are never logged; test fixtures are recorded once by script, never fetched in tests."
- Scoring, replace the last bullet with: "Provider stats enter only through ingestion (`IngestionService`, nightly cron and on-demand REST, Commissioner or admin) over matches already in `scoring_matches`. `putProviderStats` is package-private. Provider fetches are keyed by (adapter key, external match id) in `ingest_fetches`, and any run reuses one younger than `fetch-reuse` at no budget cost, so dataset versions and rooms never cause duplicate calls. Each match applies in one transaction (match advisory lock, diff, write, recompute every room on the dataset); a no-change diff writes nothing. Unmapped or invalid rows are held raw with one alert and resolved by an admin through `ingest_player_maps`. Runs are append-only records with at most one running per dataset; budgets derive from them."
- Shared infrastructure, add: "`IngestionExecutor` is a single-thread background executor; runs left running at boot become interrupted."

## Risks
- Fan-out: one match recomputes every room on the dataset in one transaction. Accepted at hobby scale; a 50-room test sets the baseline.
- Deadlock with manual entry: rule rows are locked in room-id order after the match lock; a two-thread test covers it.
- The provider shape drifts: the mapper is pure and fixture-tested, and a non-retryable parse error makes the match X4 and never affects auctions (R-13).
- Quota changes at the provider: every limit is configuration, and the decision record keeps the arithmetic so it can be redone.
- A reused fetch can be up to 15 minutes old, so a correction posted inside that window waits for the next run. Accepted; fetch-reuse is configuration, and 0 turns reuse off.
- No real matches exist until fixture sync ships (deferred, Q-1 A). Accepted because the app is not live; the demo-world seed scripts supply matches for dev and e2e.
- A recorded fixture could leak the key: the record script strips it and refuses to save, and `check-secrets.sh` backs that up.
