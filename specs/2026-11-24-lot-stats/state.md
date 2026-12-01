---
feature: 2026-11-24-lot-stats
phase: done
status: approved
g1: none
g2: approved:Shanerex:2026-11-30
g3: none
bump: minor
next: open a PR; a human merges
---
# State: 2026-11-24-lot-stats

## Log
<!-- Append one line per event: YYYY-MM-DD phase: what happened. -->
- 2026-11-24 intake (summary): out-of-band quick spec from 13; why: judge the lot by real stats, no photo; who: managers, advisor as input; one format by pack priority IPL > T20I > T20, else the empty line; formats, fields and copy in the pack only; advisor sees current lot only; lot card redrawn and approved before build; done-when: card shows stats or empty state at 390/1440 beside the mock.
- 2026-11-30 intake: lot card mock redrawn (stats panel below the name; Explorations 3ab-3ae) and approved by the human; design README row added.
- 2026-11-30 intake: data source: season data import (career stats per format); provider ingestion stays off.
- 2026-11-30 intake: deferred to 2026-11-02-22-llm-gateway: current-lot stats in the advisor prompt (advisor module is scaffolding only).
- 2026-11-30 plan: kept in the quick lane by the human despite 5 layers; quick.md drafted.
- 2026-11-30 plan: g2 approved by Shanerex; quick.md final; build started.
- 2026-11-30 build: T-1..T-6 done; V15; server ITs, web tests, lint and Playwright lot-stats (390, 1440, new tab) green; deferred: advisor prompt part to 22; fixed one banned word in an IngestionService comment so check-agnostic passes
- 2026-11-30 verify: all tasks ticked (commit 08061b0); rx:qa started.
- 2026-11-30 verify: rx:qa pass (AC-1..AC-5, no blockers); review.md final; asked for bump.
- 2026-11-30 verify: bump minor; human skipped /code-review on the branch; close started.
- 2026-12-01 close: learning 2026-11-30-agnostic-script-reads-comments (decision written in build); quick.md and state.md trimmed to caps; rx-check done green.
- 2026-12-01 verify: /code-review medium on PR #22: 8 findings fixed (pack heading and games-played wording, import errors for non-object career, non-text leaves, any-case prefix, spaces, played-only formats, edited-row stats, startup snapshot backfill).
