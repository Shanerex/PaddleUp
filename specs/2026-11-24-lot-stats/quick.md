---
status: final
---
# Quick: 2026-11-24-lot-stats

## Change
The lot card swaps the player photo for career stats in one format, the first the player has in the
pack's priority list. Stats arrive with the App Admin season data import (ingestion is off through P1).
The pack names formats, groups, fields and the empty-state line. Design refs: Auction A Spotlight
scenes `live`, `lotStatsOne`, `lotStatsFallback`, `lotNoStats` (Explorations 3ab-3ae, approved 2026-11-30).

## Acceptance criteria
- AC-1: The pack declares a validated career-stats block (formats in priority order, groups and fields with labels, empty-state line); a bad block fails load naming the field; cricket declares IPL, T20I, T20; the stub pack passes with no block.
- AC-2: The season import takes optional career stats per format; rows with an undeclared format or field are skipped with a reason in the report; a new Flyway migration keeps the append-only triggers; rooms read stats only via the packs service and dto.
- AC-3: The lot sent by REST snapshot and broadcast carries the first format in pack priority the player has, empty groups dropped, or "no stats"; the server picks, never the client.
- AC-4: The web lot card renders the panel as mocks 3ab-3ae (below the name, header with format, matches and LOT badge, four-cell DM Mono rows, or the empty state); labels from the pack; no photo slot; checked at 390 and 1440.
- AC-5: `scripts/check-agnostic.sh` passes; no core code, schema or UI string names a format, group or field.

## Tasks
- [x] T-1 (AC-1, AC-5): Pack schema and validator for the career-stats block; cricket pack data; stub-pack test without it.
- [x] T-2 (AC-2): Flyway migration for per-player career stats on season dataset players; packs model, repository, dto.
- [x] T-3 (AC-2): Season data import parses and validates the optional career-stat columns; report reasons for skipped rows.
- [x] T-4 (AC-3): Auction lot dto gains the chosen-format stats (server-side priority pick, empty groups dropped); snapshot and broadcast tests.
- [x] T-5 (AC-4): Web lot card stats panel per the mock; regenerate API types; component tests for both groups, one group, the fallback format and none.
- [x] T-6 (AC-1, AC-4): Demo world seed carries career stats for a few players; Playwright check of the lot card at 390 and 1440.
