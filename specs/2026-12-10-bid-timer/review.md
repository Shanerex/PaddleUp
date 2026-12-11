---
status: final
---
# Review: 2026-12-10-bid-timer

## QA
Pass 1 (2026-12-10) failed on AC-17 and T-27; fix loop 1 cleared both. Pass 2 (2026-12-11):
Ran: `./mvnw -q verify` (687 unit + 790 IT, 0 fail, dev), `npx vitest run` (75 files, 904 pass), check-agnostic ok; e2e lot-timer.spec.ts 4/4 (dev run).
- AC-1..AC-13 pass: LotTimerRulesTest, LotTimerIT, RoomConfigIT/ValidatorTest, RtmIT, AuctionRecoveryIT, LotTimerMigrationIT, live.test.ts, audit.test.ts.
- AC-14 pass, weak: advisor package is stubs; reducer test plus source scan.
- AC-15 pass: AgnosticSeasonCycleIT green, check-agnostic ok.
- AC-16 pass: FR-43 reworded; no T_open/T_bid left.
- AC-17 pass: lot-timer.spec.ts covers row, bounds, sheet, notice, new and stale tab at 390/1440. Pairs for 3ah, 3ai (both widths) and 8r (1440) match. Minor: 390 settings shot is above the fold (row asserted visible by the spec).
- AC-18 pass: pre-live save writes no event, audit row or broadcast.
- T-27 pass: seedRoom takes `lot`; every e2e spec converted.
- Deviations: Squad rules row in room-wizard.tsx (plan correction, accepted); notice copy "starting with Lot N" approved by owner, mock paddle.js updated; server fixtures 20s to 10s accepted; tasks.md now 40 lines.
- Not caused by this feature (6 e2e fails): home-redesign 390/1440 409 setup to retention (RoomStateMachine untouched; stale spec); schedule.spec.ts (4) + shots schedule (2) confirm timeout after midnight (schedule code untouched). Neither run on main.

## Security
- SEC-1 minor, fixed: ControlRules.lotTimer refuses seconds outside 5-30 (Reason.OUT_OF_RANGE), LotTimerRulesTest covers it.
- Checked clean: Commissioner authz before range check; strict integer coercion (REST + STOMP); V17 static, idempotent, null-safe; event persisted before broadcast; audit from/to/actor only; no client clock; advisor isolated; seed scripts hold no secrets.
- Info: next 16.4.3 pinned, unchanged by this diff; advisory not checked offline. Track outside this spec.

## Verdict
pass. No blocking items.
