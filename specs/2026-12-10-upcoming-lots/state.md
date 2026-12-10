---
feature: 2026-12-10-upcoming-lots
phase: done
status: approved
g1: none
g2: approved:Shanerex:2026-12-10
g3: none
bump: minor
next: open a PR; a human merges
---
# State: 2026-12-10-upcoming-lots

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-12-10 intake (summary): P0 addition, quick lane, FR-41 amended; every member incl. observer sees an "Up next" read-only sheet (rest of current set, whole next set, re-open first, last-set note, main round only); server builds it from the queue; FR-123 unchanged (advisor never sees it); design refs 3aj/3ak approved on design/2026-12-10-timer-upcoming-lots; parallel with 2026-12-10-bid-timer (second to merge rebases and regenerates generated.ts)
- 2026-12-10 plan+build (summary): quick.md 5 ACs / 5 tasks; g2 approved by Shanerex; T-1..T-5 done (4c550c2..d4e7f1f): UpcomingLots builder, AuctionStateDto upcoming + upcomingLastSet (no extra broadcast, clients refetch on non-bid events), advisor boundary test, Up next chip + sheet, Playwright pairs at 390/1440
- 2026-12-10 fix1: F-1/F-5 UpcomingLots takes leading re-opened lots off the queue head first, works out current and next sets from the rest, upcomingLastSet = nothing cut off; rows carry a new `reopened` flag (UpcomingLotDto, generated.ts, matches springdoc) so the sheet groups a re-opened lot under its own set noted "Re-opened, back next"
- 2026-12-10 fix1: F-2 first non-re-opened row is the current set before lot 1 opens; F-3 group key is index + first lot no; F-4 AdvisorBoundaryTest is now an ArchUnit class-dependency rule (AuctionStateDto, UpcomingLotDto, AuctionService#state) proven on fixtures in com.paddleup.boundaryfixture (advisor module has no classes yet); F-6 e2e last-set check asserts upcomingLastSet and the note only
- 2026-12-10 fix1: verified UpcomingLotsTest, AdvisorBoundaryTest, AuctionUpcomingIT, 897 vitest, check-agnostic, make lint, upcoming Playwright on alt ports (pairs refreshed)
- 2026-12-10 verify: QA round 2 PASS (make test 1530 server + 897 web); one finding left: an open re-opened lot shrinks Up next; owner chose fix now (loop 2)
- 2026-12-10 verify: owner approved the re-opened group note "Re-opened, back next" as built; the mock scene gets added to the design source afterwards; bump minor
- 2026-12-10 fix2: F-7 UpcomingLots takes the current set from the first non-re-opened queued lot when the open or just-closed lot is itself a re-open (same rule as before lot 1); web upcomingGroups uses the same rule (open lot numbered above the first non-re-opened row = re-open); verified UpcomingLotsTest (+5), AdvisorBoundaryTest, AuctionUpcomingIT, 900 vitest, make lint, check-agnostic; no layout change so Playwright not re-run
- 2026-12-10 verify: QA round 3 PASS at db3172b (F-1..F-7 resolved); review.md final; phase close
- deferred to a later spec: shared-fixture test so the server and web re-open rules for Up next cannot drift apart
- deferred to a design branch: draw the re-opened group ("Re-opened, back next") in the Auction A Spotlight source, approved as built 2026-12-10
- 2026-12-10 close: decisions managers-see-set-order-advisor-does-not and upcoming-lots-built-by-server-from-queue; state log collapsed
- 2026-12-10 close: rx-check done green; phase done
