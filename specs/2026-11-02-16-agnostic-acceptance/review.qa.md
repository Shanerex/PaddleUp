---
status: draft
---
# QA review: 2026-11-02-16-agnostic-acceptance

Ran: `./mvnw -q -Dit.test=AgnosticSeasonCycleIT -Dtest=CoreAgnosticTest verify` in the quick worktree. AgnosticSeasonCycleIT 1 run, 0 failures; CoreAgnosticTest 3 run, 0 failures. `scripts/check-agnostic.sh`: ok. `git diff main --name-only`: the IT, quick.md, state.md only.

- AC-1 pass: roomFromThePack creates the room from preset 0 and checks currency, purse, role ids, restricted tag against the pack. Two managers join by invite code and franchises are read from the DB. Admin imports the CSV via /api/admin/datasets (201, 6 imported, no row errors). The pool's roles and tags are asserted against the pack.
- AC-2 pass: runAuction drives 6 lots to `end_auction`. Four lots are sold, two are unsold, and one bid is refused with `rejected:quota` (restricted-category guard). The summary asserts 6 lots, 4 sold, 2 unsold, no open flags, every squad legal (flag none, squadShort 0), and purses equal to the preset purse minus spend.
- AC-2 audit pass: the audit entries match the auction_events counts for bid_accepted (4), lot_sold (4), lot_unsold (2), main_done and auction_ended. Seqs are strictly increasing and all present in the event log. The refusal is checked in auction_rejections (reason quota), consistent with refusals not being events.
- AC-3 pass: the stat sheet fields equal the pack statSchema exactly. Expected totals are computed from the pack's default rules (PerUnit, ThresholdBonus, BandedRate, EventTypeBonus, AppearanceBonus, role-conditional). Both players are entered via the Commissioner PUT. Two recomputeRoom calls plus one recompute leave scoring_points and the standings JSON identical.
- AC-4 pass: standings rank 1 and 2 totals match the expected values per franchise. The results list and match view match (franchise points, scorers, mine). The keeper breakdown lines sum to the total and cite all five rule ids. The outfield breakdown has exactly the perUnit and appearance lines.
- AC-5 pass: roles, tags, stats, rules and currency come from PackService. Literals left (pack id, set names "Opening"/"Closing", match id, player names) are test data, not role/tag/stat/currency ids. `git diff main -- server/src/main web/src packs` is empty.
- T-1, T-2, T-3 done: each maps to an assertion block above.
- T-4 partial: I did not run full `make test` or `make lint`; that stays with the builder's gate. The IT is named *IT, so `verify` includes it.
- Note (non-blocking): the AC-2 audit check covers the business kinds the script produces. Lifeline and RTM events do not occur in this cycle.

Verdict: PASS. No blocking AC-n.
