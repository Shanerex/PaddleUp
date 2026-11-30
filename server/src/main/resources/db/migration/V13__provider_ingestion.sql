-- Provider ingestion: run records, per-match state, a fetch cache, admin player maps, held rows and
-- alerts. Additive only. Runs are append-only records (a running row may be updated until it ends).
-- Timestamps are timestamptz (stored UTC).

CREATE TABLE ingest_runs (
    id                  uuid        PRIMARY KEY,
    dataset_id          uuid        NOT NULL REFERENCES season_datasets (id),
    trigger_kind        text        NOT NULL,
    -- NULL for the nightly schedule.
    actor               uuid        REFERENCES users (id),
    room_id             uuid        REFERENCES rooms (id),
    started_at          timestamptz NOT NULL,
    ended_at            timestamptz,
    outcome             text        NOT NULL,
    refusal             text,
    provider_calls      int         NOT NULL DEFAULT 0 CHECK (provider_calls >= 0),
    reused_fetches      int         NOT NULL DEFAULT 0 CHECK (reused_fetches >= 0),
    -- Counts of matches by result; they are filled when the run ends and equal the rows of
    -- ingest_run_matches.
    applied_count       int         NOT NULL DEFAULT 0,
    unchanged_count     int         NOT NULL DEFAULT 0,
    not_completed_count int         NOT NULL DEFAULT 0,
    failed_count        int         NOT NULL DEFAULT 0,
    not_fetched_count   int         NOT NULL DEFAULT 0,
    refused_count       int         NOT NULL DEFAULT 0,
    held_count          int         NOT NULL DEFAULT 0,
    not_fetched         text[]      NOT NULL DEFAULT ARRAY[]::text[],
    CONSTRAINT ingest_runs_trigger_valid CHECK (trigger_kind IN ('nightly', 'on_demand')),
    CONSTRAINT ingest_runs_outcome_valid CHECK (
        outcome IN ('running', 'ok', 'partial', 'failed', 'interrupted', 'refused'))
);

-- At most one active run per dataset.
CREATE UNIQUE INDEX ingest_runs_one_running_idx ON ingest_runs (dataset_id) WHERE outcome = 'running';
CREATE INDEX ingest_runs_started_idx ON ingest_runs (started_at DESC);
CREATE INDEX ingest_runs_room_idx ON ingest_runs (room_id, started_at DESC) WHERE room_id IS NOT NULL;
CREATE INDEX ingest_runs_dataset_idx ON ingest_runs (dataset_id, started_at DESC);

CREATE TABLE ingest_run_matches (
    run_id     uuid    NOT NULL REFERENCES ingest_runs (id),
    match_id   text    NOT NULL,
    result     text    NOT NULL,
    held_rows  int     NOT NULL DEFAULT 0,
    reused     boolean NOT NULL DEFAULT false,
    PRIMARY KEY (run_id, match_id),
    CONSTRAINT ingest_run_matches_result_valid CHECK (
        result IN ('applied', 'unchanged', 'not_completed', 'failed', 'not_fetched', 'refused'))
);

-- Where each dataset match stands: not_completed at the provider, applied, or failed (last fetch).
CREATE TABLE ingest_match_state (
    dataset_id    uuid        NOT NULL,
    match_id      text        NOT NULL,
    status        text        NOT NULL,
    completed_at  timestamptz,
    last_run_id   uuid        REFERENCES ingest_runs (id),
    attempts      int         NOT NULL DEFAULT 0,
    PRIMARY KEY (dataset_id, match_id),
    FOREIGN KEY (dataset_id, match_id) REFERENCES scoring_matches (dataset_id, match_id),
    CONSTRAINT ingest_match_state_status_valid CHECK (status IN ('not_completed', 'applied', 'failed'))
);

-- The last sheet fetched per (adapter key, external match id), reused for a short window so one real
-- match is fetched once across dataset versions and rooms. A cache, not a log: it is overwritten.
CREATE TABLE ingest_fetches (
    adapter_key        text        NOT NULL,
    external_match_id  text        NOT NULL,
    sheet              jsonb       NOT NULL,
    completed          boolean     NOT NULL,
    completed_at       timestamptz,
    fetched_at         timestamptz NOT NULL,
    run_id             uuid        REFERENCES ingest_runs (id),
    PRIMARY KEY (adapter_key, external_match_id),
    CONSTRAINT ingest_fetches_sheet_size CHECK (octet_length(sheet::text) <= 262144)
);

-- An admin's choice of dataset player for a provider player id (season_players is immutable).
CREATE TABLE ingest_player_maps (
    dataset_id          uuid        NOT NULL REFERENCES season_datasets (id),
    provider_player_id  text        NOT NULL,
    season_player_id    uuid        NOT NULL REFERENCES season_players (id),
    mapped_by           uuid        NOT NULL REFERENCES users (id),
    mapped_at           timestamptz NOT NULL,
    PRIMARY KEY (dataset_id, provider_player_id)
);

CREATE TABLE ingest_alerts (
    id                  uuid        PRIMARY KEY,
    dataset_id          uuid        NOT NULL REFERENCES season_datasets (id),
    kind                text        NOT NULL,
    provider_player_id  text        NOT NULL,
    match_id            text        NOT NULL,
    reason              text        NOT NULL,
    status              text        NOT NULL DEFAULT 'open',
    created_at          timestamptz NOT NULL,
    resolved_by         uuid        REFERENCES users (id),
    resolved_at         timestamptz,
    CONSTRAINT ingest_alerts_kind_valid CHECK (kind IN ('unmapped', 'invalid_row')),
    CONSTRAINT ingest_alerts_status_valid CHECK (status IN ('open', 'mapped', 'dismissed'))
);

-- One alert ever per unmapped player of a dataset, even after it is dismissed; and one invalid-row
-- alert per player and match.
CREATE UNIQUE INDEX ingest_alerts_unmapped_idx
    ON ingest_alerts (dataset_id, provider_player_id) WHERE kind = 'unmapped';
CREATE UNIQUE INDEX ingest_alerts_invalid_idx
    ON ingest_alerts (dataset_id, match_id, provider_player_id) WHERE kind = 'invalid_row';
CREATE INDEX ingest_alerts_status_idx ON ingest_alerts (status, created_at);

-- Rows kept raw and unscored: an unmapped player, or a line that failed validation.
CREATE TABLE ingest_held_rows (
    dataset_id          uuid        NOT NULL,
    match_id            text        NOT NULL,
    provider_player_id  text        NOT NULL,
    raw                 jsonb       NOT NULL,
    reason              text        NOT NULL,
    field               text,
    alert_id            uuid        NOT NULL REFERENCES ingest_alerts (id),
    held_at             timestamptz NOT NULL,
    PRIMARY KEY (dataset_id, match_id, provider_player_id),
    FOREIGN KEY (dataset_id, match_id) REFERENCES scoring_matches (dataset_id, match_id),
    CONSTRAINT ingest_held_rows_raw_size CHECK (octet_length(raw::text) <= 16384)
);

CREATE INDEX ingest_held_rows_player_idx ON ingest_held_rows (dataset_id, provider_player_id);

-- Run records are append-only: never deleted or truncated, and fixed once the run has ended.
CREATE FUNCTION ingest_runs_guard() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'UPDATE' AND OLD.outcome = 'running' THEN
        RETURN NEW;
    END IF;
    RAISE EXCEPTION '% is append-only', TG_TABLE_NAME;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER ingest_runs_guard
    BEFORE UPDATE OR DELETE ON ingest_runs
    FOR EACH ROW EXECUTE FUNCTION ingest_runs_guard();

CREATE TRIGGER ingest_runs_no_truncate
    BEFORE TRUNCATE ON ingest_runs
    FOR EACH STATEMENT EXECUTE FUNCTION scoring_log_reject_change();

CREATE TRIGGER ingest_run_matches_no_update_delete
    BEFORE UPDATE OR DELETE ON ingest_run_matches
    FOR EACH ROW EXECUTE FUNCTION scoring_log_reject_change();

CREATE TRIGGER ingest_run_matches_no_truncate
    BEFORE TRUNCATE ON ingest_run_matches
    FOR EACH STATEMENT EXECUTE FUNCTION scoring_log_reject_change();
