-- Retention and right to match. A franchise's previous squad is set by the Commissioner before
-- the auction is scheduled; custom_cost is the per-player retention cost when the room prices
-- retentions by hand. A pool reset or a removed franchise takes its rows with it.
CREATE TABLE room_previous_squads (
    room_id         uuid   NOT NULL REFERENCES rooms (id),
    franchise_id    uuid   NOT NULL REFERENCES franchises (id) ON DELETE CASCADE,
    pool_player_id  uuid   NOT NULL REFERENCES room_pool_players (id) ON DELETE CASCADE,
    custom_cost     bigint CHECK (custom_cost IS NULL OR custom_cost >= 0),
    position        int    NOT NULL,
    PRIMARY KEY (room_id, pool_player_id)
);

CREATE INDEX room_previous_squads_franchise_idx
    ON room_previous_squads (room_id, franchise_id, position);

-- Set by the auction when a Continue schedule freezes the previous squads, cleared at go-live:
-- while set, pool edits that remove or change a previous-squad player are refused.
ALTER TABLE rooms ADD COLUMN retention_locked boolean NOT NULL DEFAULT false;
