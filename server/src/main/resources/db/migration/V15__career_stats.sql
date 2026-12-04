-- Career stats shown on the auction lot card (spec 2026-11-24-lot-stats).
-- season_players.career_stats: the player's record per format as imported, keyed by format id:
--   {"<format>": {"played": <int or null>, "groups": {"<group>": {"<field>": "<text>"}}}}
-- Null when the import carried none. Added columns do not touch the append-only triggers from V6,
-- which still reject every update, delete and truncate.
-- auction_lots.career_stats: the one format the lot card shows, chosen at go-live from the pack's
-- priority list and frozen with the card:
--   {"format": "<id>", "played": <int or null>, "groups": [{"id": "<group>", "values": [{"id": "<field>", "value": "<text>"}]}]}
-- Null when the player has none in any format.

ALTER TABLE season_players
    ADD COLUMN career_stats jsonb CHECK (career_stats IS NULL OR jsonb_typeof(career_stats) = 'object');

ALTER TABLE auction_lots
    ADD COLUMN career_stats jsonb CHECK (career_stats IS NULL OR jsonb_typeof(career_stats) = 'object');
