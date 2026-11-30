tags: [ingestion, review, concurrency, rx]
Provider ingestion went through 7 /code-review rounds; each round found new important races (boot cleanup vs admitted runs, admin map vs concurrent apply, quota vs retries, cache read/write failures).
The state matrix covered lifecycle states but not concurrent actors (nightly job, Commissioner, admin, boot, shutdown) acting on one dataset.
For any background job with budgets or admin overrides, add an actor x shared-row matrix and failure-of-each-dependency list before G2.
The feature shipped toggled off (paddleup.ingestion.enabled) with the rest deferred.
