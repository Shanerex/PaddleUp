tags: [auction, advisor, fr-123, upcoming-lots]
Managers see what is coming up: the "Up next" sheet lists the rest of the current set and the whole next set, in play order, for every room member (observer included).
FR-123 is unchanged: the advisor never sees upcoming lots, the remaining pool or set order. An ArchUnit rule (AdvisorBoundaryTest) fails the build if any advisor class depends on AuctionStateDto, UpcomingLotDto or AuctionService#state.
Why: knowing who is still to come is the main human input to "go for this lot or wait"; the AI must not get that edge or leak it.
Rejected: hiding set order from everyone (owner feedback while testing P0), and a text-match boundary test (missed passing the whole state through).
