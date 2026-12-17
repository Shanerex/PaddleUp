---
status: final
---
# Quick: 2026-12-16-auction-fast-path

## Change
The server broadcasts a bid and then answers it. The answer (via Vercel and fra) usually arrives before the
broadcast (via jnb), but the screen waits for the broadcast, and in between the dock shows the just-bid
amount as tappable again. The accepted answer gains `nextBid`, and the web applies it as an early copy of
my own `bid_accepted` broadcast, in seq order through the live feed's existing patch path. The server stays
the only authority, and no event, schema or broadcast changes. Design refs: AuctionBidDock.dc.html (sending,
leading); no new screen.

## Acceptance criteria
- AC-1: An accepted bid's answer carries `nextBid`, equal to the matching `bid_accepted` broadcast's `nextBid` and the state's `nextBid` after it, also for a repeated intent id; rejections and control answers carry none.
- AC-2: When the answer's seq is the screen's next seq on the open lot, the price, leader, timer and next bid update from the answer without waiting for the broadcast; the later broadcast only replaces the Bids feed copy, which lists the bid once.
- AC-3: An answer that arrives ahead of earlier events applies right after them in seq order with no re-read; until the screen reaches its seq the dock shows "Raising paddle…", never the just-bid amount as tappable; after 2 s without catching up the state is re-read.
- AC-4: Every existing bid, notice, reconnect and Commissioner behaviour is unchanged (the existing unit, IT and e2e suites stay green).
- AC-5: Tap to "You're on top" is measured on prod before and after (the owner's connection, 20 bids each); the medians and p90 are logged in state.md.

## Tasks
- [x] T-1 (AC-1): Outcome and IntentResultDto gain `nextBid` (Ladder.next on the runner's ladder, fresh and replayed); extend AuctionNextBidIT (answer vs state vs StompProbe broadcast, repeated intent).
- [x] T-2 (AC-1): Regenerate web/src/api/generated.ts from springdoc.
- [x] T-3 (AC-2, AC-3): live.ts `ownBid(event)`: unsynced goes to the buffer, the next seq patches, a gap stashes early and drains after each patch, a refetch drops the stash at or below lastSeq, and the broadcast replaces the feed copy; live.test.ts cases.
- [x] T-4 (AC-3, AC-4): useBid gets `onAccepted` and `awaitSeq`; auction-view wires `live.ownBid` and holds `sending` until `state.lastSeq >= awaitSeq`, re-reading after 2 s; useBid.test.ts and view tests.
- [x] T-5 (AC-2, AC-4): e2e bidding.spec.ts holds the STOMP frames with page.routeWebSocket, asserts "You're on top" from the answer alone, then one feed entry after release; dock pairs at 390 and 1440.
- [ ] T-6 (AC-5): Measure prod before and after deploy (click to dock `data-state="leading"`, entry regions noted); decision record 2026-12-16-bid-answer-early-copy.
