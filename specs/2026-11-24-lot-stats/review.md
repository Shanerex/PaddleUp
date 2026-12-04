---
status: final
---
# Review: 2026-11-24-lot-stats

## QA
Ran: server `./mvnw verify` (665 tests, 0 failures), web `npm test` (626 passed) and `npm run lint`,
`scripts/check-agnostic.sh` (ok), Playwright `e2e/lot-stats.spec.ts` on alt ports 8082/3002 against
paddleup_quick (3 passed), then read the 390 and 1440 pair shots beside Explorations 3ab-3ae.

- AC-1: pass. `CareerStatsBlockTest` (valid block in order, absent block loads as none, bad block fails naming the field, non-object fails); `CricketPackTest` for IPL/T20I/T20 with batting and bowling fields; stub pack loads with no block.
- AC-2: pass. `PlayerRowRulesTest` and `SeasonDatasetServiceIT` skip rows with an undeclared format or field and report `career.<path>` with the reason; CSV and JSON inputs give equal results; `CareerStatsStorageIT` covers V15 round trip and that the append-only triggers still reject update/delete; `AuctionRoomPort` reaches stats only via `SeasonDatasetService` and packs dto.
- AC-3: pass. `CareerStatsPickerTest` (first format in pack priority, empty groups dropped, undeclared ignored); `AuctionLotStatsIT` (REST snapshot, lot-opened broadcast event, frozen across reload, none when no stats); the e2e also asserts the REST lot's `stats` presence per state. Pick is server-side; the client only matches ids to pack labels.
- AC-4: pass. `components.test.tsx` covers both groups, one group, fallback format without matches, none, no block, no photo slot; e2e checks all four states at 390 and 1440 (title, groups, LOT badge, no img, no sideways scroll); pair shots match mocks 3ab-3ae for the panel (header, LOT badge, four-cell DM Mono rows, empty state). Surrounding card differences (sub-line, last-season, role short label) are mock sample data, not this change.
- AC-5: pass. `check-agnostic.sh` ok; the client test asserts the card text names no format, group or stat; labels and empty-state line come from the pack.
- T-1..T-6: all ticked and each has its evidence above; T-6 demo seed (`scripts/demo/players.mjs`) not run by me, the Playwright seed covers the same path.

Notes (non-blocking):
- `LotDto.stats` is omitted when none ("absent means no stats"), which AC-3 reads as the lot saying no stats; the e2e and ITs confirm the client then shows the pack's line.
- Advisor-prompt stats are deferred to 2026-11-02-22-llm-gateway per state.md; out of this spec.

## Security
Not run, quick lane.

## Verdict
pass. Blocking: none.
