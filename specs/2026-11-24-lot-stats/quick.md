---
status: final
---
# Quick: 2026-11-24-lot-stats

## Change
The auction lot card swaps the player photo for the player's career stats in one format, the first
the player has in the pack's priority list. The stats arrive with the App Admin season data import,
because provider ingestion is off through P1. The pack names the formats, groups, fields and the
empty-state line, so core code names none of them. Design refs: Auction A Spotlight scenes `live`,
`lotStatsOne`, `lotStatsFallback`, `lotNoStats` (Explorations 3ab-3ae, approved 2026-11-30).

## Acceptance criteria
- AC-1: The pack declares a career-stats block: formats in priority order (id, label), groups in order
  (id, label, fields as id and label) and the empty-state line. It is validated on load, and a bad block
  fails pack loading with a message naming the field. The cricket pack declares IPL, T20I, T20 with
  batting (runs, avg, sr, hs) and bowling (wkts, econ, avg, best). The stub second pack passes
  with no block and zero core changes.
- AC-2: The season data import takes optional career stats per player per format. A row whose format
  or field the pack does not declare is skipped, and the import report gives the reason. Stats are kept
  with the dataset's players in a new Flyway migration (append-only triggers still hold), and rooms
  read them only through the packs service and dto.
- AC-3: The auction lot the server sends (REST snapshot and broadcast) carries the stats for the first
  format in pack priority that the player has. A group with no values is left out. With none, the lot
  says "no stats", and the client renders the pack's empty-state line. The choice is made on the
  server, never on the client.
- AC-4: The web lot card renders the panel as in mocks 3ab-3ae: below the name, a header with format
  label, matches and the LOT badge, then groups as four-cell rows in DM Mono tabular, or the empty
  state. Labels come from the pack. The photo slot is gone. Each frame is checked beside its mock at
  390 and 1440.
- AC-5: `scripts/check-agnostic.sh` passes, and no core code, schema or UI string names a format,
  group or field.

## Tasks
- [x] T-1 (AC-1, AC-5): Pack schema and validator for the career-stats block; cricket pack data; stub-pack test without it.
- [x] T-2 (AC-2): Flyway migration for per-player career stats on season dataset players; packs model, repository, dto.
- [x] T-3 (AC-2): Season data import parses and validates the optional career-stat columns; report reasons for skipped rows.
- [x] T-4 (AC-3): Auction lot dto gains the chosen-format stats (server-side priority pick, empty groups dropped); snapshot and broadcast tests.
- [x] T-5 (AC-4): Web lot card stats panel per the mock; regenerate API types; component tests for both groups, one group, the fallback format and none.
- [x] T-6 (AC-1..AC-5): Demo world seed carries career stats for a few players; Playwright check of the lot card at 390 and 1440.
