#!/usr/bin/env bash
# Records the free cricket provider's responses once, as test fixtures. Run by a human with their
# own free key; `make test` never runs it and never calls the provider.
#
#   CRICKETDATA_API_KEY=<your free key> ./scripts/record-provider-fixtures.sh [output-dir]
#
# Output (default server/src/test/resources/adapters/cricketdata): fixtures.json (the match list),
# scorecard-completed.json and scorecard-not-completed.json. Costs 3 of the day's 100 free hits.
# The key is read from the environment only. It is sent through curl's stdin config so it is not in
# the process list, and it is stripped from the saved files together with the account fields
# (`apikey`, `info`). If any key text remains, nothing is saved and the script exits non-zero.
# CRICKETDATA_BASE_URL overrides the API base (the self-test points it at a local stub).
set -euo pipefail
cd "$(dirname "$0")/.."

KEY="${CRICKETDATA_API_KEY:-}"
if [ -z "$KEY" ]; then
  echo "record-provider-fixtures: set CRICKETDATA_API_KEY to your own free key" >&2
  exit 2
fi
BASE="${CRICKETDATA_BASE_URL:-https://api.cricapi.com/v1}"
OUT="${1:-server/src/test/resources/adapters/cricketdata}"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

# One GET with the key in a stdin curl config; the URL (and so the key) is never printed.
fetch() { # path, extra-query, outfile
  printf 'url = "%s/%s?apikey=%s%s"\n' "$BASE" "$1" "$KEY" "$2" |
    curl -sS --fail --max-time 30 --config - -o "$3" 2>&1 | sed "s/$KEY/<key>/g" >&2 || return 1
  [ -s "$3" ]
}

echo "record-provider-fixtures: fetching the match list" >&2
fetch matches "&offset=0" "$work/matches.raw" || { echo "record-provider-fixtures: match list failed" >&2; exit 1; }

# Pick one ended and one not-ended match (T20 first), then strip account fields.
python3 -I - "$work" <<'PY'
import json, sys, os
work = sys.argv[1]
raw = json.load(open(os.path.join(work, "matches.raw")))
data = raw.get("data") or []
def pick(ended):
    pool = [m for m in data if bool(m.get("matchEnded")) == ended and m.get("id")]
    t20 = [m for m in pool if str(m.get("matchType", "")).lower() == "t20"]
    return (t20 or pool or [None])[0]
done, openm = pick(True), pick(False)
if not done or not openm:
    sys.exit("need at least one ended and one not-ended match in the list")
open(os.path.join(work, "ids"), "w").write(done["id"] + "\n" + openm["id"] + "\n")
clean = {k: v for k, v in raw.items() if k not in ("apikey", "info")}
json.dump(clean, open(os.path.join(work, "fixtures.json"), "w"), indent=2, sort_keys=True)
PY

completed_id="$(sed -n 1p "$work/ids")"
open_id="$(sed -n 2p "$work/ids")"
echo "record-provider-fixtures: fetching two scorecards" >&2
fetch match_scorecard "&id=$completed_id" "$work/c.raw" || { echo "record-provider-fixtures: scorecard failed" >&2; exit 1; }
fetch match_scorecard "&id=$open_id" "$work/o.raw" || { echo "record-provider-fixtures: scorecard failed" >&2; exit 1; }

python3 -I - "$work" <<'PY'
import json, sys, os
work = sys.argv[1]
for raw_name, out in (("c.raw", "scorecard-completed.json"), ("o.raw", "scorecard-not-completed.json")):
    raw = json.load(open(os.path.join(work, raw_name)))
    clean = {k: v for k, v in raw.items() if k not in ("apikey", "info")}
    json.dump(clean, open(os.path.join(work, out), "w"), indent=2, sort_keys=True)
PY

for f in fixtures.json scorecard-completed.json scorecard-not-completed.json; do
  if grep -qF -- "$KEY" "$work/$f"; then
    echo "record-provider-fixtures: the key text is still in $f; nothing saved" >&2
    exit 1
  fi
done

mkdir -p "$OUT"
cp "$work/fixtures.json" "$work/scorecard-completed.json" "$work/scorecard-not-completed.json" "$OUT/"
echo "record-provider-fixtures: saved 3 files to $OUT; add the 429 and malformed files by hand, then commit" >&2
