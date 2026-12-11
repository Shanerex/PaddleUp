tags: [auction, timer, rooms, event-log, replay, migration]
One lot timer per room (5-30 s, default 10) replaces openSeconds/bidSeconds: the opening clock and every bid reset; gap and RTM step timers unchanged. After go-live it lives only in the log (`auction_started.lotSeconds`, then `lot_timer_changed {from, to}` from the Commissioner `lot_timer` control); room config is never written back.
State keeps `lotSeconds` (in force, next lot) and `openLotSeconds` (copied at `lot_opened`, used for that lot's bid resets and restart resume), so a change starts with the next lot in every phase and replays the same. The value already in force is refused `unchanged` (stored under the intent id, no event).
Old rooms: Flyway V17 maps lotSeconds = clamp(coalesce(bidSeconds, 10), 5, 30), drops the old keys, bumps config_version (stale tab gets 409); an old log replays with the same clamp. Integer fields are strict app-wide (float or string is 400).
Why: one number to reason about, one source of truth per phase, replayable after a restart.
Rejected: map-on-read keeping old API fields; writing changes back to rooms.config; `seconds` on every lot_opened; lenient coercion for the new field only.
