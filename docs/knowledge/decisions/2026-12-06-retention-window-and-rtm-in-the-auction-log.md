tags: [retention, rtm, auction, event-log, replay]
Previous squads live in rooms (room_previous_squads, Commissioner-set, audited); the window and right to match live in the auction event log.
A Continue `scheduled` event freezes the retention snapshot; `retention_closed` applies it; go-live seeds purses and squads from it.
Retained players get lot numbers after the played lots and never enter the queue; an RTM offer reuses the open lot's deadline for each of its three steps.
Why: replay, audit, tick timers and intent ids come free from the one log. Rejected: a rooms-side `retention` state with its own close scheduler (a second recovery path).
