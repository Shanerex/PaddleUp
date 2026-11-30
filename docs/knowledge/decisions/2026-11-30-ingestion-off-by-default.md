tags: [ingestion, scoring]
Provider ingestion is off by default (`paddleup.ingestion.enabled=false`) through P0 and P1: no nightly job, and the room and admin triggers answer 409 `ingestion_disabled`.
Why: the human is not confident in the free-tier provider path yet; a switch keeps the code and tests without letting it write points unattended.
P0 and P1 scoring comes from manual entry now and a later App Admin score-file import (follow-up spec) that updates points and the leaderboard.
Turn on with env `PADDLEUP_INGESTION_ENABLED=true`; no migration, and run history, alerts and manual stats stay available.
