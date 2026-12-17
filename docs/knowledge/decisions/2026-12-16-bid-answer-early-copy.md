tags: [auction, latency, server-authority, web-live]
An accepted bid's REST answer carries nextBid, and the bidder's screen applies it as an early copy of its own bid_accepted broadcast, in seq order through live.ts's patch path; the later broadcast only replaces the feed copy, and a gap waits for earlier events (re-read after 2 s).
Chosen over route changes (a Singapore VM, a Cloudflare Tunnel, Fly + DB in Frankfurt), which the owner declined: the answer (Vercel bom1, Fly fra) usually beats the WebSocket broadcast (Fly jnb), and the server stays the only authority with no event, schema or broadcast change.
Measured on prod, owner's connection, 20 bids, tap to dock leading: median 586 to 526.5 ms, p90 619 to 548 ms. Rivals' screens are unchanged.
Why: the bidder's own tap is the latency they feel; the rest of the gap to NFR-2's ~500 ms is network, left to a later speed spec or a route change.
