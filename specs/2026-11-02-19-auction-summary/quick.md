---
status: final
---
# Quick: 2026-11-02-19-auction-summary

## Change
FR-52: once the auction is `ended`, the Auction tab shows "Hammer's down": every franchise's squad
size, spend and purse left, plus a validation report flagging any franchise below the squad minimum or
a role minimum (frozen `SquadRules`). The Commissioner resolves a flag by assigning an unsold player at
base price or waiving the minimum with a reason; both are auction events, logged before broadcast and
shown in the audit log. Design refs: App Screens 9k-9n (Room `summary`, `summaryResolve`,
`summaryManager`, `summaryClear`). The Report Card link stays hidden until 25-report-card.

## Acceptance criteria
- AC-1: `GET /api/rooms/{id}/auction/summary` is refused before `ended`; after it, any member gets each franchise's squad count, spend, purse left and its unmet minimums (squad and per role, role ids from the pack), plus lot, sold and close-time totals.
- AC-2: The summary page matches 9k (Commissioner, flag banner with Resolve), 9m (manager, no Resolve) and 9n (every squad legal) at 390 and 1440; a row opens that franchise's squad.
- AC-3: Resolve (9l) lists unsold players who fill the gap; one over the franchise's purse, squad max or a category quota is shown but not pickable. Assigning adds the player at base, cuts the purse and clears the flag once the minimum is met.
- AC-4: Waive needs a reason (sanitised, length-capped); the flag shows as waived and no longer counts as open.
- AC-5: Assign and waive are Commissioner-only, only after `ended`, written to the event log before broadcast, replayed on restart, and listed in the audit log; a stale or repeated request is refused without a second change.
- AC-6: Works on the stub football pack with zero core changes; no core string names a sport, role or currency.

## Tasks
- [x] T-1 (AC-1, AC-6): Summary query in the auction service over the replayed state and `SquadRules`; endpoint, DTO, tests on both packs.
- [x] T-2 (AC-3, AC-5): `FLAG_ASSIGNED` event kind: guard (role, phase, purse, max, quota), reducer, replay test, audit entry.
- [x] T-3 (AC-4, AC-5): `FLAG_WAIVED` event kind with reason: validation, reducer, replay test, audit entry.
- [x] T-4 (AC-2): Summary page on the Auction tab (9k, 9m, 9n), Report Card link hidden; regenerate API types.
- [x] T-5 (AC-3, AC-4): Resolve sheet (9l) with assign and waive, refresh after success, error on refusal.
- [x] T-6 (AC-2, AC-3, AC-4, AC-5): e2e: close, resolve both ways, new tab and stale sheet, 390 and 1440 beside the mocks.
