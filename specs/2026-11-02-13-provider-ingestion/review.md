---
status: final
---
# Review: 2026-11-02-13-provider-ingestion

## QA
- Re-verify after fix loop 6 (toggle): `make test` exit 0 (server 674 ITs, 0 failures; web 620); `make lint` exit 0 incl. check-agnostic, check-secrets. Not run: network-off build, browser (no UI in scope).
- AC-1 to AC-16 hold with `paddleup.ingestion.enabled=true` in tests (AbstractIngestionIT, IngestionApiIT, NightlyIsolationTest). AC-2 minor: no hobby-use ToS judgment in the decision record.
- Toggle (fix loop 6, no task in tasks.md): default off; room/admin triggers 409 `ingestion_disabled` after auth, no run row, ingest_calls row or adapter call; nightly job bean absent; read and alert routes work. IngestionDisabledIT (7 tests). Minors: blank matchId 400 precedes the toggle check unpinned; no test boots the shipped default with no override.
- Fixed with tests across loops 1-5: CR-1 to CR-5, CR-7, CR-9 to CR-16, CR-18, CR-20 to CR-27, CR-29, CR-34, check-secrets leaks; CR-19 partly.
- Deferred by the human (state.md): CR-6, CR-28, CR-30, CR-35, CR-38 to CR-41; nits CR-17, CR-19 rest, CR-31 to CR-33, CR-36, CR-37, CR-42, CR-43.
- G3 flags: new `paddleup.ingestion.enabled` (default false) and `IngestionService` constructor arg; pure mapPlayerId vs plan "one call per method"; `DataAdapter.available()`, `AdapterCallException.quotaExhausted()`; `attempts` counts nightly looks only; V14 `ingest_calls`, `nightly-attempts`, V14 check-agnostic exemption; over-long ids keyed 111 chars + `~` + 16 hex SHA-256.
- /code-review (high) round 7: nothing on the toggle. Important, all already deferred: CR-35 (`CricketdataScorecardMapper.java:252`), CR-38 (`FetchSource.java:72`), CR-28 (`IngestionService.java:286`), CR-30 (`MatchApplier.java:179` admin map vs concurrent apply leaves row held). Nits: CR-42, CR-40, CR-36, CR-37/CR-19 (deferred); new CR-44 nit `IngestionService.java:287` @EventListener returning int publishes a stray event each boot.

## Security
Re-verify after fix loop 6: no blocker or major; toggle clean (401 from SecurityConfig, Commissioner/admin check before `requireEnabled()`, refusal before `admit()` so no row, budget or provider call; fixed refusal message; default off in properties and application.yml).
- minor (open): `scripts/record-provider-fixtures.sh:57-58` match ids unescaped into curl stdin config.
- minor (open): `CricketdataAdapter.java:113` provider reply read whole, no size cap.
- minor (open): quota stop lasts one run, contract says rest of day (CR-42).

## Verdict
pass on QA and security. Remaining code-review items are deferred by the human; provider ingestion ships off by default through P0/P1.
