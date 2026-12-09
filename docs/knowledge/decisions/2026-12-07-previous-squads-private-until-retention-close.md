tags: [retention, privacy, auction, audit, broadcast]
While the retention window is open, previous squads, costs and which franchise saved picks are visible only to the owning franchise and the Commissioner.
The `scheduled` event carries no snapshot; `retention_saved` drops franchiseId for other viewers in broadcast, replay and audit; after close everyone sees them.
Accepted: managers can still count `retention_saved` events (S4-1).
The pool-short warning (R-17) is Commissioner-only in state, events and audit.
