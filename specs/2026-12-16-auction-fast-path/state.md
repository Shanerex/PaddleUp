---
feature: 2026-12-16-auction-fast-path
phase: build
status: blocked
g1: none
g2: approved:Shanerex:2026-12-16
g3: none
bump: none
next: owner: decide when to take the AC-5 after run (manual prod deploy of this branch, or after merge)
---
# State: 2026-12-16-auction-fast-path

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-12-16 intake: seeded from a brainstorm with the owner (plan ~/.claude/plans/p0-was-launched-but-streamed-honey-*.md). The P0 owner saw 550-700 ms from tapping Bid until "You're on top" (NFR-2 asks for under ~500 ms). The server takes p50 36 ms after the Singapore move, and the rest is network: the bid POST goes through Vercel bom1 and enters Fly at fra (450-700 ms per warm request); the WebSocket enters at jnb (about 700 ms per round trip). The owner declined route fixes (a Singapore VM, a Cloudflare Tunnel, Fly + DB in Frankfurt) and chose code only, scoped to the bidder's own tap. Quick lane: about 5 ACs and 6 tasks, nothing with a lifetime. Design refs: AuctionBidDock.dc.html (sending, leading); no new screen. The expected gain is 0-250 ms on the bidder's own screen; rivals' screens are unchanged
- 2026-12-16 intake: deferred to a later speed spec (not seeded): no full state re-read on lot_sold/lot_opened (the ~1 s Bid lock at each new lot), timer-only re-render, parallel auction screen loads, server bid-path DB trims (under 30 ms); any host or route change stays the owner's call
- 2026-12-16 plan: G2 approved by Shanerex on quick.md (5 ACs, 6 tasks); phase build. T-6 prod measurements need the owner
- 2026-12-16 build: T-1..T-5 done and green (make test, make lint, tsc, bidding e2e 7/7; dock pairs at 390 and 1440 in web/test-results/fast-path); T-6 left open: needs the owner's prod before/after numbers
- 2026-12-16 build: owner reports an informal "before" of about 550-700 ms per bid on prod (no 20-bid median/p90 yet); console snippet offered to take the AC-5 numbers
- 2026-12-17 build: prod entry regions confirmed for the before run: Vercel bom1, Fly fra (median/p90 still to come)
- 2026-12-17 build: AC-5 before on prod (owner connection, Vercel bom1, Fly fra, 20 bids, tap to dock data-state=leading): median 586 ms, p90 619 ms
