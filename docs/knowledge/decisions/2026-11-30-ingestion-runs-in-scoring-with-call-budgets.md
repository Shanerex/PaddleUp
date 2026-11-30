tags: [ingestion, scoring, budgets]
Provider ingestion lives in scoring; packs only hold the adapters (DataAdapter, packs.adapter.<key>) and datasets.
Each run is an append-only ingest_runs record with per-match results, so its counts always add up; refusals are recorded too.
Provider calls are budgeted per call in ingest_calls (daily total, nightly reserve, per-room and per-run caps), counted under a global lock before the call is made.
Fetched sheets are cached in ingest_fetches per (adapter, match) for 15 minutes so rooms on one dataset share a paid call.
Unmapped or invalid rows are held with a single alert per player and resolved by an admin map; the scorecard never blocks a match.
