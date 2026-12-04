tags: [scoring, leaderboard, consistency]
Standings, match views, player matches and breakdowns are built on each GET from `scoring_points` and auction owners; nothing aggregated is stored.
Why: every recompute, manual save/clear and rule edit shows on the next read with no invalidation path, and repeat reads are byte-identical (AC-6).
Rejected: a stored standings table (extra write path to keep in step) and SQL window views (ties and movement hard to unit test, logic split across layers).
Revisit if p95 read time goes over 200 ms.
