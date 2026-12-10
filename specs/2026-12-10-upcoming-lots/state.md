---
feature: 2026-12-10-upcoming-lots
phase: verify
status: draft
g1: none
g2: approved:Shanerex:2026-12-10
g3: none
bump: minor
next: QA round 3, review.md, close
---
# State: 2026-12-10-upcoming-lots

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-12-10 intake: feature created by the owner as a P0 addition before deployment; quick lane (a read-only view, nothing with a lifetime); build order in docs/roadmap.md "P0 additions"
- 2026-12-10 intake: scope: FR-41 amended (managers see what is coming up); module: auction (view), web
- 2026-12-10 intake: depends on: 2026-11-02-09-auction-controls (merged)
- 2026-12-10 intake: why: knowing who is still to come in this set and the next is the main input to "go for this lot or wait".
- 2026-12-10 intake: who: every room member on the auction screen, Commissioner observer included.
- 2026-12-10 intake: rule: an "Up next" chip opens a read-only sheet: the rest of the current set, then the whole next set, in play order, each lot with lot number, role, name, tags and base price (pack labels and currency only). In the last set there is no next group and a note says so. A re-opened lot comes back next, ahead of the list. Main round only; in the accelerated round the chip is hidden (not mocked).
- 2026-12-10 intake: server builds the list from the live queue (server is the authority); it is part of the auction state a client reads on connect and after each lot change, not a separate client computation.
- 2026-12-10 intake: boundary: FR-123 is unchanged. The advisor still never sees upcoming lots, the remaining pool or set order; this list must never reach an advisor prompt. Decision record at close: managers may see set order, the advisor may not.
- 2026-12-10 intake: design refs: Auction A chip row (Up next) and scenes upcoming (Explorations 3aj) and upcomingLast (3ak). Approved by the owner 2026-12-10 on the design branch design/2026-12-10-timer-upcoming-lots.
- 2026-12-10 intake: parallel with 2026-12-10-bid-timer (main checkout): both touch AuctionStateDto, AuctionViews, generated.ts and the auction chip row; whichever merges second rebases and regenerates web/src/api/generated.ts.
- 2026-12-10 intake: done-when: the sheet lists the right lots for mid-set, last-set and after a skip or re-open, matches 3aj/3ak at 390 and 1440, survives a new tab, and no advisor code path reads it.
- 2026-12-10 plan: quick.md drafted on feature/2026-12-10-upcoming-lots (5 ACs, 5 tasks)
- 2026-12-10 plan: g2 approved by Shanerex; phase build
- 2026-12-10 build: T-1 done (UpcomingLots builder + UpcomingLotDto, 11 unit tests green)
- 2026-12-10 build: T-2 done (AuctionStateDto upcoming + upcomingLastSet via AuctionViews; clients refetch state on every non-bid event so no extra broadcast; AuctionUpcomingIT + restart test green)
- 2026-12-10 build: T-3 done (AdvisorBoundaryTest scans advisor sources for upcoming/AuctionStateDto; check-agnostic ok)
- 2026-12-10 build: T-4 done (generated.ts regenerated; Up next chip + read-only sheet per 3aj/3ak; unit + AuctionView tests green, 893 web tests)
- 2026-12-10 build: T-5 done (web/e2e/upcoming.spec.ts green on alt ports; pairs in web/test-results/upcoming/pair-{390,1440}-{mid-set,last-set}.png beside 3aj/3ak)
- 2026-12-10 build: T-1..T-5 done (4c550c2..d4e7f1f); phase verify
- 2026-12-10 fix1: F-1/F-5 UpcomingLots takes leading re-opened lots off the queue head first, works out current and next sets from the rest, upcomingLastSet = nothing cut off; rows carry a new `reopened` flag (UpcomingLotDto, generated.ts, matches springdoc) so the sheet groups a re-opened lot under its own set noted "Re-opened, back next"
- 2026-12-10 fix1: F-2 first non-re-opened row is the current set before lot 1 opens; F-3 group key is index + first lot no; F-4 AdvisorBoundaryTest is now an ArchUnit class-dependency rule (AuctionStateDto, UpcomingLotDto, AuctionService#state) proven on fixtures in com.paddleup.boundaryfixture (advisor module has no classes yet); F-6 e2e last-set check asserts upcomingLastSet and the note only
- 2026-12-10 fix1: verified UpcomingLotsTest, AdvisorBoundaryTest, AuctionUpcomingIT, 897 vitest, check-agnostic, make lint, upcoming Playwright on alt ports (pairs refreshed)
- 2026-12-10 verify: QA round 2 PASS (make test 1530 server + 897 web); one finding left: an open re-opened lot shrinks Up next; owner chose fix now (loop 2)
- 2026-12-10 verify: owner approved the re-opened group note "Re-opened, back next" as built; the mock scene gets added to the design source afterwards; bump minor
- 2026-12-10 fix2: F-7 UpcomingLots takes the current set from the first non-re-opened queued lot when the open or just-closed lot is itself a re-open (same rule as before lot 1); web upcomingGroups uses the same rule (open lot numbered above the first non-re-opened row = re-open); verified UpcomingLotsTest (+5), AdvisorBoundaryTest, AuctionUpcomingIT, 900 vitest, make lint, check-agnostic; no layout change so Playwright not re-run
