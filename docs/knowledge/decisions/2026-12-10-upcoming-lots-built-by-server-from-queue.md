tags: [auction, upcoming-lots, server-authority]
The upcoming list is part of AuctionStateDto, built by UpcomingLots from the live queue: leading re-opened lots first, then the rest of the current set, then the whole next set; upcomingLastSet is true when nothing is cut off. Empty outside a live main round.
When the open or just-closed lot is a re-open, or before lot 1, the current set is the first non-re-opened queued lot's set. UpcomingLotDto carries a `reopened` flag so the web never guesses from numbers alone.
No new broadcast: clients already refetch state on every non-bid event.
Why: server is the only authority; a client-side list would drift on skip, re-open and restart.
