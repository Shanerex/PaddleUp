-- One lot timer per room: openSeconds and bidSeconds become lotSeconds (5-30, default 10), the
-- stored bidSeconds clamped into range. config_version is bumped so a settings tab opened before
-- this migration gets 409 stale_version on save instead of silently resetting the timer.
-- Rooms that already hold lotSeconds are left alone, so the script is safe to apply twice.
UPDATE rooms
SET config = (config - 'openSeconds' - 'bidSeconds')
             || jsonb_build_object(
                  'lotSeconds',
                  LEAST(30, GREATEST(5, COALESCE((config ->> 'bidSeconds')::int, 10)))),
    config_version = config_version + 1
WHERE NOT jsonb_exists(config, 'lotSeconds');
