---
status: final
---
# Requirements: 2026-11-02-13-provider-ingestion

## Problem
Hand-typing every match sheet (spec 12) does not last a season. A nightly and on-demand job must pull completed matches through the pack adapter from a free provider, map players and rescore without drift, never dropping an unmappable player (FR-80, FR-83, FR-142, NFR-5, NFR-6, NFR-10). Also closes the 11 deferral on MatchStatsService write authz and validation.

## Run state x entry-point matrix
One dataset match, by entry point. Apply = store provider stats and recompute every room whose dataset has the match, in one transaction (R-8). Manual overrides win (spec 12 matrix, Provider ingest column). A = app admin, C = Commissioner of a room whose dataset has the match.
| State | Nightly | On-demand (A or C) | Resolve alert (A) | Restart mid-run |
|---|---|---|---|---|
| X0 not completed at provider | skipped | reported "not completed" | n/a | n/a |
| X1 completed, never applied | fetch, map, apply -> X2, or X3 | same | n/a | run INTERRUPTED; next run applies |
| X2 applied, clean | completed within 7 days: changed values replace provider values only, unchanged no-op; older: skipped | re-fetched at any age | n/a | no change |
| X3 applied, open alerts | mapped rows rescored; held rows stay held, no second alert | same | map: held rows applied, rescored; dismiss: kept unscored | no change |
| X4 last fetch failed | retried per R-13 | same | n/a | as X1 |
| Run active for the dataset | refused (R-7) | refused naming the run | allowed | n/a |
| Room in cooldown or over budget | not affected | C refused with retry time; A not subject to room limits | n/a | n/a |
| Match outside C's room dataset, or caller not C or A | n/a | member 403, non-member 404 | non-A 403 | n/a |

## Requirements
- R-1: Core calls one adapter interface per pack: list fixtures, fetch completed-match stats in the pack stat schema, map external player ids; no sport, stat or provider name in core (FR-142, FR-141).
- R-2: The cricket adapter implements it for the provider chosen in R-3; a stat the provider cannot supply is left absent, not zero, so manual entry can fill it. The stub football adapter in tests runs the full cycle with zero core changes (NFR-12).
- R-3: Free providers only. A decision record in docs/knowledge/decisions compares the free options (cricketdata.org the default candidate) on free-tier quota against a full season, IPL scorecard completeness and hobby-use ToS, and picks one on that evidence; manual entry stays the fallback (NFR-6, NFR-10, PRD 7.5). Swapping provider changes only the adapter.
- R-4: A nightly job at a configured UTC time and an on-demand trigger share one code path over completed dataset matches; nightly also re-fetches applied matches completed in the last 7 days, older ones only on demand.
- R-5: An app admin may trigger any dataset match; a Commissioner only matches in their own room's dataset. A member who is not Commissioner gets 403, a non-member 404.
- R-6: The shared free quota cannot be drained: a Commissioner run obeys a per-room cooldown and a per-room daily call budget and is refused with the retry time; a daily provider-call budget reserves a share for the nightly run; one run is capped at a call budget, and hitting it ends the run PARTIAL naming what was not fetched (all configured).
- R-7: At most one run is active per dataset; a trigger during a run is refused with the active run's id.
- R-8: A player maps by external id to the pool player; one fetch applies to every room whose dataset has the match, atomically: stats stored and all those rooms recomputed in one transaction, else nothing of that match is applied and other matches continue.
- R-9: Ingestion writes provider values only, never a manual override; re-ingesting the same data leaves every total, points row and log entry unchanged (NFR-5, spec 12 R-6, R-9).
- R-10: Deferred from 11: MatchStatsService write methods (putProviderStats) are reachable only from the ingestion service, never from REST. They refuse an unknown stat or event type, a value outside the pack min/max (else 0 to 1,000,000) and an unnormalised scale (spec 12 R-3, R-8); a refused row is quarantined unscored with its reason, raises an admin alert, and the rest of the match is applied.
- R-11: An unmapped player is never dropped: the raw row is kept unscored and one open alert exists per (dataset, provider player id) however many runs see it (FR-83). An app admin resolves it by mapping to a pool player (mapping stored, held rows applied, rescored) or dismissing; others are refused. REST only.
- R-12: Each run appends an immutable record (trigger, actor or schedule, start and end UTC, counts seen, applied, unchanged, held, failed, refused, outcome) readable by an app admin (NFR-8).
- R-13: A provider error, timeout or rate limit is retried a bounded number of times with backoff, then the match is X4 and the run ends PARTIAL or FAILED; auctions and room reads are unaffected.
- R-14: The provider key comes from configuration, is never logged or committed; `make test` makes no live provider call and tests the cricket adapter on recorded fixtures.

## Acceptance criteria
- AC-1: One adapter contract test passes for the cricket adapter on a recorded fixture and the stub football adapter, and a build test fails if core main sources hold a provider, sport or stat literal (R-1, R-2).
- AC-2: The decision record lists at least two free options with quota-versus-season arithmetic, scorecard completeness and ToS link, names the pick and the manual fallback, and chooses no paid option (R-3).
- AC-3: A nightly and an on-demand run over one fixture give the same stored stats, one points row per (room, match, player) and equal totals; a match not completed at the provider stores nothing and the run reports it (R-4, R-9).
- AC-4: A nightly run re-fetches a match completed 6 days ago and skips one completed 8 days ago; an on-demand run re-fetches the 8-day match (R-4).
- AC-5: A Commissioner run on a match in their room's dataset applies it and updates every room holding it; a match outside that dataset is refused and not fetched (R-5).
- AC-6: A non-Commissioner member gets 403, a non-member 404, a signed-out caller 401; an app admin triggers any dataset match (R-5).
- AC-7: A second Commissioner run inside the cooldown is refused with the retry time and makes no provider call, and is accepted after it; a room over its daily budget is refused while another room's Commissioner and an app admin still run (R-6).
- AC-8: With the shared daily budget spent by Commissioner runs the nightly run still fetches from its reserved share; with a run cap of 2 and 5 matches due, 2 are fetched and the run ends PARTIAL listing the other 3 (R-6).
- AC-9: A second trigger during a run is refused naming the active run; two simultaneous triggers start one run (R-7).
- AC-10: A match in two rooms of one dataset is fetched once and both rooms update, a room outside it is untouched; a forced recompute failure leaves that match as before while the run's other matches apply (R-8).
- AC-11: With a manual override on a field a changed provider value updates only fields without an override and that field's points stay; running ingestion twice leaves identical totals and adds no override-log entry (R-9).
- AC-12: putProviderStats has no REST route; a row with an unknown stat or event type, a negative, over-max or over-4-decimal value is quarantined with the field named, one admin alert is raised and the other players' stats apply (R-10).
- AC-13: An unmappable player keeps the raw row unscored with one alert, still one after three more runs; mapping it applies the row, changes that player's points once and resolves the alert; dismissing keeps it unscored; a non-admin gets 403 (R-11).
- AC-14: 3 transient errors then success applies the match; errors beyond the retry limit leave it X4 and the run PARTIAL or FAILED, and the next run applies it; a run killed mid-way is INTERRUPTED after restart and the next run completes with no duplicate rows (R-13, R-8, R-12).
- AC-15: Every run, refused and failed ones included, has a record whose counts add up to the matches seen; an app admin reads it and a room member does not (R-12).
- AC-16: A search of logs and the repo finds no provider key, and `make test` passes with the network off (R-14).

## Out of scope
- Leaderboard and drill-down (FR-82, spec 14), live scoring (FR-84), historical backfill and Player Intel (FR-120), web push (FR-100), paid providers, per-room providers.
- Web UI for alerts and runs: deferred to a follow-up spec, drawn in docs/design/source and approved first.
