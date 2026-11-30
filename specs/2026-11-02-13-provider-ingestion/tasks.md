---
status: final
---
# Tasks: 2026-11-02-13-provider-ingestion

## Tasks
<!-- Each task cites at least one existing AC. Tick to - [x] when done. -->
No UI tasks: the web UI for alerts and runs is out of scope (requirements), so there are no Design refs.

- [x] T-1 (AC-2): Write the decision record `docs/knowledge/decisions/2026-11-24-free-cricket-data-provider.md`. It compares at least two free options (cricketdata.org as the default candidate) on quota per season, scorecard completeness and a ToS link, then picks one and names manual entry as the fallback. The pick sets `<key>`.
- [x] T-2 (AC-1): Add `completed` and `completedAt` to `StatSheetDto`, with a back-compat constructor. Add `AdapterCallException(retryable, safeMessage)`. Document the one-call-per-method and omit-absent contract on `DataAdapter`. Unit tests.
- [x] T-3 (AC-1): Write the abstract `DataAdapterContractTest` and the test-only stub football adapter, and run the full cycle on the stub pack.
- [x] T-4 (AC-1, AC-16): Write `CoreAgnosticTest` (main sources outside `packs.adapter`, including adapter keys and hosts) with its self-test. Exclude `packs/adapter/` in `scripts/check-agnostic.sh` and its self-test.
- [x] T-5 (AC-16): Write `scripts/record-provider-fixtures.sh` (Q-2 A). It reads the key from env, saves the responses under `server/src/test/resources/adapters/<key>/` with the key and any account fields stripped, and fails if the key text remains. A self-test runs it against a local stub server. It is not part of `make test`.
- [x] T-6 (AC-1, AC-16): The human runs T-5 once with their own free key and commits the files: a completed match, a not-completed match and a fixture list. Hand-made 429 and malformed-body files are added beside them.
- [x] T-7 (AC-1): Write `<Key>ScorecardMapper` (pure, provider JSON to `StatSheetDto`). A stat the provider lacks is absent, not 0. Fixture tests.
- [x] T-8 (AC-1, AC-14, AC-16): Write `<Key>Adapter` and `<Key>Properties`: RestClient with timeouts, retryable classification, one call per method, key redaction. Run the contract test on the fixtures through MockRestServiceServer.
- [x] T-9 (AC-1): Add `adapterKey` to `packs/cricket-t20.json` in place; the version stays 1.1.0 (Q-3 A). Test that the pack loads with the adapter resolved and that `manualEntryOnly` is false.
- [x] T-10 (AC-16): Add `scripts/check-secrets.sh` to `make lint`, with a self-test. Add a log-capture test with a sentinel key. Confirm `make test` passes with no network.
- [x] T-11 (AC-10, AC-13, AC-15): Write the migration `V<next>__provider_ingestion.sql`: runs, run matches, match state, `ingest_fetches`, player maps, held rows and alerts, with their indexes and triggers. The IT asserts the append-only and unique-index behaviour.
- [x] T-12 (AC-7, AC-8): Write `IngestionProperties` with the Q-4 defaults and validation, and the repositories for the new tables. Defaults: cron 02:30 UTC, cooldown 15m, fetch-reuse 15m, room 10 calls a day, 100 a day with 40 reserved for nightly, run cap 30, 3 retries at 1s, 2s, 4s.
- [x] T-13 (AC-13): Add `SeasonDatasetService.providerIndex(datasetId)` (one query). Write the player-mapping resolution order: admin map first, then the dataset provider id.
- [x] T-14 (AC-12): Make `MatchStatsService.putProviderStats` package-private. Write the provider-line validator (vocabulary, `StatValues.check`, reason and field). Assert that no REST route reaches it.
- [x] T-15 (AC-10, AC-11, AC-12, AC-13): Write `MatchApplier`: match advisory lock, map, hold, quarantine, diff, write, then recompute rooms in id order. An unchanged diff writes nothing. One alert per player.
- [x] T-16 (AC-10): IT: a match in two rooms of one dataset updates both, and a room on another dataset is untouched. A forced recompute failure rolls back only that match.
- [x] T-17 (AC-11): IT: an override field keeps its value and points when the provider value changes, while other fields update. Two runs give identical totals and points rows and add no override-log entry.
- [x] T-18 (AC-3, AC-4): Write `IngestionRunner` due-match selection over `scoring_matches` only, nightly (refetch-days) and on-demand (any age). Matches not completed are reported. IT for the 6-day and 8-day matches.
- [x] T-19 (AC-14): Add the retry loop with an injectable `Sleeper`. Errors past the limit leave the match X4; partial and failed outcomes. IT: 3 transient errors then success.
- [x] T-20 (AC-9, AC-14): Write `IngestionService` triggers, run insert and refusal, and the `IngestionExecutor`. At boot, running rows become interrupted. IT: two simultaneous triggers start one run, and a kill mid-way followed by the next run leaves no duplicate rows.
- [x] T-21 (AC-7, AC-8): Write `IngestionBudget`: room cooldown, room daily budget, global daily budget with the nightly reserve, and the run cap (not_fetched list, partial). IT for both ACs.
- [x] T-22 (AC-10, AC-7): Write `FetchSource`. It upserts `ingest_fetches` after each successful call and reuses a row younger than fetch-reuse at no budget or run-cap cost; reuse is recorded on the run. IT: two rooms on two dataset versions with the same match make one provider call and both update. A second room's Commissioner run inside the window costs that room no budget. Setting fetch-reuse to 0 turns reuse off.
- [x] T-23 (AC-3): IT: a nightly run and an on-demand run over one fixture give the same stored stats, one points row per (room, match, player) and equal totals.
- [x] T-24 (AC-15): Derive run counts from `ingest_run_matches`. Refused runs are recorded. IT: counts add up across outcomes.
- [x] T-25 (AC-13): Write `AlertService.map` and `dismiss`. IT: one alert after three more runs; mapping changes the player's points once and resolves the alert; dismiss keeps the rows unscored.
- [x] T-26 (AC-5, AC-6, AC-7, AC-9): Write `IngestionRoomController`: 202, 401, 403 and 404, `unknown_match` with no provider call, and the 409 and 429 bodies with `retryAt`. Add the exception mapping.
- [x] T-27 (AC-6, AC-13, AC-15): Write `IngestionAdminController`: trigger, runs list and detail, alerts list, map and dismiss. Non-admin 403; a room member cannot read runs.
- [x] T-28 (AC-3): Write the nightly `@Scheduled` job (UTC cron, "-" turns it off) that calls `triggerNightly`. Test with a mutable Clock.
- [x] T-29 (AC-1, AC-16): Regenerate `web/src/api/generated.ts`. Add a README section on ingestion config, env keys and the fixture-recording script.
