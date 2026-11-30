-- Provider calls, one row per call, so the daily budgets charge each call to the UTC day it was made
-- (a run that crosses 00:00 UTC spends on both days). ingest_runs.provider_calls stays the per-run
-- total for the run cap and the API. Additive only; rows are never updated or deleted.

CREATE TABLE ingest_calls (
    id       bigserial   PRIMARY KEY,
    run_id   uuid        NOT NULL REFERENCES ingest_runs (id),
    made_at  timestamptz NOT NULL
);

CREATE INDEX ingest_calls_made_idx ON ingest_calls (made_at);
CREATE INDEX ingest_calls_run_idx ON ingest_calls (run_id);
