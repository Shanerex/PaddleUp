---
feature: 2026-11-24-lot-stats
phase: intake
status: draft
g1: none
g2: none
g3: none
bump: none
next: after 13 merges: redraw the lot card in docs/design/source and get approval, then write quick.md and /rx:next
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
