---
feature: 2026-11-02-13-provider-ingestion
phase: close
status: blocked
g1: approved:Shanerex:2026-11-24
g2: approved:Shanerex:2026-11-24
g3: approved:Shanerex:2026-11-30
bump: minor
next: rx-check done fails only on specs/2026-11-24-lot-stats (kept by human); human opens the PR
---
# State: 2026-11-02-13-provider-ingestion

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-11-02..2026-11-25 summary: intake from PRD (FR-80, FR-83, FR-142, NFR-10) plus 11's deferred authz/validation; g1 2026-11-24 (free providers only, Commissioner triggers, 7-day nightly refetch, quarantine bad rows, REST only; lot stats split to 2026-11-24-lot-stats); g2 2026-11-24 (seed-only, own key, pack 1.1.0, fetch reuse cache), 29 tasks; build T-1..T-29 green, human recorded cricketdata fixtures (key env PADDLEUP_ADAPTERS_CRICKETDATA_API_KEY), check-agnostic skips ingestion 'run'; verify: qa/security pass each round, /code-review fix loops 1-3 fixed CR-1..CR-5, CR-7, CR-10..CR-16, CR-18..CR-26 (V14 ingest_calls, DataAdapter.available(), CR-6 deferred). 2026-11-25 verify: re-verify 3: rx:qa pass, rx:security pass (1 minor); /code-review round 4 found 4 new important (CR-27 to CR-30). Blocked.
- 2026-11-25 verify: human chose fix loop 4 for CR-27 and CR-29; deferred to a follow-up spec: CR-28 (boot cleanup can interrupt a just-admitted run), CR-30 (admin map racing a run's apply of a new match), nits CR-9, CR-17, CR-19 rest, CR-31 to CR-33.
- 2026-11-25 verify: fix loop 4 done by rx:dev, test first (each new test failed on the old code), make test and make lint green. CR-27 AdapterCallException.quotaExhausted() (not retryable) set by the cricketdata mapper for the daily-quota answer; FetchSource returns QUOTA_EXHAUSTED, IngestionRunner stops calling, lists the matches not reached as not fetched with no state written (no nightly attempt used); HTTP 429/5xx/timeout and a "too many" answer stay retryable. CR-29 in-playing-xi only for players seen in a batting or bowling row; a catch-only player keeps catches without the flag (README, decision record, mapper Javadoc updated). Flag for G3: AdapterCallException gained quotaExhausted() in the DataAdapter contract. CR-28, CR-30 and the nits stay deferred.
- 2026-11-25 verify: fix loop 4 done (CR-27 quotaExhausted outcome, CR-29 in-playing-xi only for batting/bowling); final verify started.
- 2026-11-25 verify: final verify: rx:qa pass, rx:security pass (2 minors); /code-review round 5: CR-34 important (capped player id lookups), CR-9 re-rated important, nits CR-35 to CR-37. Asked human for G3.
- 2026-11-30 verify: human chose fix loop 5 for CR-34 and CR-9, bump minor; G3 asked again after re-verify.
- 2026-11-30 verify: fix loop 5 done by rx:dev, test first (new tests failed on the old code), make test and make lint green. CR-34 MatchApplier.key(): one key for storing and looking up a provider player id (the id itself up to 128 chars, else first 111 chars + '~' + 16 hex of SHA-256 of the full id), used for the held row, alert, admin-map lookup and release, so ids sharing a prefix no longer collide and the alert clears. CR-9 FetchSource.save(): an ingest_fetches write failure is logged (exception type only) and the paid fetch is returned. Tests: MatchApplierIT overLongIdsSharingAPrefix..., anOverLongIdMappedByAnAdmin..., theHeldKeyIsTheIdItself...; FetchCacheWriteIT.
- 2026-11-30 verify: fix loop 5 done (CR-34 MatchApplier.key, CR-9 cache-write failure non-fatal); re-verify 5 started.
- 2026-11-30 verify: re-verify 5: rx:qa pass, rx:security pass (2 new minors); /code-review round 6 found 6 important (CR-38 to CR-41 new, CR-35 re-rated, CR-28 raised again), nits CR-36, CR-37, CR-42, CR-43. Blocked; asked human.
- 2026-11-30 verify: human deferred all round-6 findings to a follow-up spec: CR-28, CR-35, CR-38 to CR-41 (important); nits CR-36, CR-37, CR-42, CR-43; security minors (fixture-script match ids unescaped, provider reply size uncapped). Human is weighing a follow-up feature: App Admin imports scores as a file and every room is updated with points.
- 2026-11-30 verify: G3 not given. Human asked for a toggle: provider ingestion off by default through P0 and P1 (not confident in it); P0/P1 scoring will come from an App Admin score-file import (follow-up spec) that updates points and the leaderboard. Fix loop 6 started with rx:dev for the toggle.
- 2026-11-30 verify: fix loop 6 done by rx:dev, test first (IngestionDisabledIT), make test and make lint green. paddleup.ingestion.enabled (default false, IngestionProperties; application.yml false, env PADDLEUP_INGESTION_ENABLED): NightlyIngestionJob is a bean only when true, IngestionService.triggerNightly returns nothing when false, room and admin triggers throw MatchRefusedException.ingestionDisabled (409 ingestion_disabled) after authz and before any run row, budget or provider call; reads, alert map/dismiss and manual stats unchanged. Existing ingestion ITs set enabled=true. README and decision 2026-11-30-ingestion-off-by-default.md added; no migration; OpenAPI unchanged. Flag for G3: new property and IngestionService constructor takes IngestionProperties.
- 2026-11-30 verify: fix loop 6 done (paddleup.ingestion.enabled default false; triggers 409 ingestion_disabled; nightly job bean conditional); re-verify 6 started.
- 2026-11-30 verify: re-verify 6: rx:qa pass, rx:security pass (toggle clean); /code-review round 7 nothing on the toggle, only already-deferred items plus new nit CR-44 (@EventListener returning int); CR-44 deferred with the rest. Asked human for G3.
- 2026-11-30 verify: g3 approved, bump minor; close started.
- 2026-11-30 close: decision 2026-11-30-ingestion-runs-in-scoring-with-call-budgets, learning 2026-11-30-background-jobs-need-a-concurrency-matrix; rx-check fixed state.md cap and free-provider decision length; fails only on untracked specs/2026-11-24-lot-stats, which the human chose to keep in this PR. Blocked.
