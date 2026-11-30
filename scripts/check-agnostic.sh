#!/usr/bin/env bash
# Fails if core code names a specific sport, role, stat or currency (CLAUDE.md invariant).
# It bans specific names, not the generic concepts (role, stat, currency, sport) that pack fields use.
# Scans server/src/main and web/src (or the root directories given as arguments), tests excluded.
# Word-boundary, case-insensitive. The module-private provider zone packs/adapter/<key> is the one
# place a sport or provider name may appear, so it is skipped by path.
set -u
cd "$(dirname "$0")/.."

WORDS='cricket|batter|batsman|bowler|wicket|over|overs|run|runs|all-rounder|keeper|t20|football|soccer|goal|goals|inr|usd|rupee|rupees|crore|lakh|dollar|dollars'
SYMBOLS='₹'
# Ingestion is the one place "run" is ordinary English ("an ingestion run", "/runs"), not the cricket
# stat. In the scoring module, its migration and the generated API types, a line whose only banned
# word is run or runs is allowed; any other banned word on the line still fails. ScoringAgnosticTest
# separately bans a string literal equal to a stat id in scoring.
OTHER_WORDS='cricket|batter|batsman|bowler|wicket|over|overs|all-rounder|keeper|t20|football|soccer|goal|goals|inr|usd|rupee|rupees|crore|lakh|dollar|dollars'
filter_run_words() {
  while IFS= read -r hit; do
    # Only the path part (before the first ':') picks an exemption, never the line's content.
    case "${hit%%:*}" in
      */scoring/*|*/db/migration/V13__provider_ingestion.sql|*/db/migration/V14__ingest_calls.sql|web/src/api/generated.ts)
        rest="${hit#*:}"
        rest="${rest#*:}"
        if ! printf '%s\n' "$rest" | grep -qiE -w "$OTHER_WORDS"; then continue; fi
        ;;
    esac
    printf '%s\n' "$hit"
  done
}
ROOTS=(server/src/main web/src)
if [ "$#" -gt 0 ]; then ROOTS=("$@"); fi

found=0
for root in "${ROOTS[@]}"; do
  [ -d "$root" ] || continue
  hits=$(grep -rniE -w "$WORDS" "$root" \
    --exclude='*.test.*' --exclude-dir=test --exclude-dir=node_modules --exclude-dir=.next \
    --exclude='*.png' --exclude='*.ico' 2>/dev/null | grep -vE '^[^:]*/packs/adapter/' || true)
  # Allowlist: SpringApplication.run( and the web intent helper (intents.run( and its definition), and two design-source lines that
  # use "run" as a verb, "Run the auction" (Home.dc.html) and "You run this one" (Room.dc.html lobbyAdmin).
  hits=$(printf '%s\n' "$hits" | sed -e "s/SpringApplication\.run(//g" -e "s/intents\.run(//g" -e "s/async run<T>(//g" -e 's/Run the auction\.//g' -e "s/You run this one,//g" \
    | grep -iE -w "$WORDS" | filter_run_words || true)
  sym=$(grep -rn "$SYMBOLS" "$root" --exclude='*.test.*' --exclude-dir=test 2>/dev/null || true)
  if [ -n "$hits$sym" ]; then
    printf '%s\n%s\n' "$hits" "$sym" | sed '/^$/d'
    found=1
  fi
done

if [ "$found" -ne 0 ]; then
  echo "check-agnostic: forbidden specific sport/role/stat/currency names found" >&2
  exit 1
fi
echo "check-agnostic: ok"
