---
feature: 2026-11-24-lot-stats
phase: build
status: awaiting-human
g1: none
g2: approved:Shanerex:2026-11-30
g3: none
bump: none
next: build done (T-1..T-6 ticked); run verify: /code-review on the branch, then the real-browser check
---
# State: 2026-11-24-lot-stats

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-11-24 intake: feature created out-of-band, raised during 13 requirements; lane: quick (move to full if it overflows)
- 2026-11-24 intake: why: managers want to judge the player on the block by real stats; the mock's player image is not wanted.
- 2026-11-24 intake: who: managers on the live auction screen; the advisor (Team Table) as an input.
- 2026-11-24 intake: scope: replace the player image on the auction lot card with the player's career batting and bowling stats; pass the same stats to the advisor prompt for the current lot.
- 2026-11-24 intake: format priority: show one format, first present in IPL > T20I > T20; none present shows "no stats available for player".
- 2026-11-24 intake: constraint: the formats, their priority, stat fields and the empty-state string live in the cricket pack; core names none (stub pack must pass unchanged).
- 2026-11-24 intake: constraint: advisor sees only the current lot's stats (no upcoming lots or pool); stats come through the pack data adapter (13) or seed data, never from the client.
- 2026-11-24 intake: UI: lot card must be redrawn in docs/design/source (image replaced by stats panel) and approved before build.
- 2026-11-24 intake: depends on: 2026-11-02-13-provider-ingestion (adapter); overlaps 23 player-intel lot-card facts grid deferral.
- 2026-11-24 intake: done-when: the lot card shows the chosen format's batting and bowling stats or the empty state, at 390 and 1440 beside the approved mock, and the advisor prompt includes them.
- 2026-11-30 intake: lot card mock redrawn (stats panel below the name; Explorations 3ab-3ae) and approved by the human; design README row added.
- 2026-11-30 intake: data source: season data import (career stats per format); provider ingestion stays off.
- 2026-11-30 intake: deferred to 2026-11-02-22-llm-gateway: current-lot stats in the advisor prompt (advisor module is scaffolding only).
- 2026-11-30 plan: kept in the quick lane by the human despite 5 layers; quick.md drafted.
- 2026-11-30 plan: g2 approved by Shanerex; quick.md final; build started.
- 2026-11-30 build: T-1..T-6 done; V15; server ITs, web tests, lint and Playwright lot-stats (390, 1440, new tab) green; deferred: advisor prompt part to 22; fixed one banned word in an IngestionService comment so check-agnostic passes
