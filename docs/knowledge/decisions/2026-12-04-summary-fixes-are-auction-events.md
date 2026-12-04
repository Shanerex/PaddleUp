tags: [auction, event-log, summary]
Post-auction flag fixes (assign an unsold player at base, waive a minimum with a reason) are auction events (`FLAG_ASSIGNED`, `FLAG_WAIVED`), not room-level edits.
They go through the shared decideAndCommit path: logged before broadcast, replayed on restart, listed in the audit log.
The summary itself is a read over the replayed state and frozen `SquadRules`, so no summary table exists to drift.
Rejected: a separate squad-adjustment API, which would bypass the log and the Commissioner audit trail.
