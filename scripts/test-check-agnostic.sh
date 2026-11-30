#!/usr/bin/env bash
# Self-test for check-agnostic.sh: a specific name must fail, generic concept words must pass.
set -u
here="$(cd "$(dirname "$0")" && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

mkdir -p "$tmp/runok/scoring/service" "$tmp/runbad/scoring/service" "$tmp/runcore/rooms/service"
echo '// the ingestion run and its runs' >"$tmp/runok/scoring/service/Job.java"
echo '// the ingestion run and the wicket' >"$tmp/runbad/scoring/service/Job.java"
echo '// the run of play' >"$tmp/runcore/rooms/service/Job.java"
mkdir -p "$tmp/bad" "$tmp/good" "$tmp/zone/packs/adapter/feed" "$tmp/nearzone/packs/service"
echo 'int wicket = 0;' >"$tmp/zone/packs/adapter/feed/Mapper.java"
echo 'int wicket = 0;' >"$tmp/nearzone/packs/service/Bad.java"
echo 'int wicket = 0;' >"$tmp/bad/Bad.java"
printf 'List<String> roles;\nString currencyCode;\nString stat;\nlong sports;\n' >"$tmp/good/Good.java"

# Exemptions look at the path only: a line that merely mentions an exempt path is still checked.
mkdir -p "$tmp/mention/rooms/service"
echo '// see /packs/adapter/ and /scoring/ for the wicket' >"$tmp/mention/rooms/service/Doc.java"
mkdir -p "$tmp/mentionrun/rooms/service"
echo '// /scoring/ and the run of play' >"$tmp/mentionrun/rooms/service/Doc.java"

fail=0
if "$here/check-agnostic.sh" "$tmp/mention" >/dev/null 2>&1; then
  echo "test-check-agnostic: FAIL, a line mentioning /packs/adapter/ was exempted" >&2
  fail=1
fi
if "$here/check-agnostic.sh" "$tmp/mentionrun" >/dev/null 2>&1; then
  echo "test-check-agnostic: FAIL, a line mentioning /scoring/ got the run exemption" >&2
  fail=1
fi
if "$here/check-agnostic.sh" "$tmp/bad" >/dev/null 2>&1; then
  echo "test-check-agnostic: FAIL, 'wicket' was not rejected" >&2
  fail=1
fi
if ! "$here/check-agnostic.sh" "$tmp/good" >/dev/null 2>&1; then
  echo "test-check-agnostic: FAIL, generic words were rejected" >&2
  fail=1
fi
if ! "$here/check-agnostic.sh" "$tmp/zone" >/dev/null 2>&1; then
  echo "test-check-agnostic: FAIL, the packs/adapter zone was not skipped" >&2
  fail=1
fi
if "$here/check-agnostic.sh" "$tmp/nearzone" >/dev/null 2>&1; then
  echo "test-check-agnostic: FAIL, a name outside the adapter zone was not rejected" >&2
  fail=1
fi
if ! "$here/check-agnostic.sh" "$tmp/runok" >/dev/null 2>&1; then
  echo "test-check-agnostic: FAIL, 'run' in the scoring module was rejected" >&2
  fail=1
fi
if "$here/check-agnostic.sh" "$tmp/runbad" >/dev/null 2>&1; then
  echo "test-check-agnostic: FAIL, another banned word next to 'run' was not rejected" >&2
  fail=1
fi
if "$here/check-agnostic.sh" "$tmp/runcore" >/dev/null 2>&1; then
  echo "test-check-agnostic: FAIL, 'run' outside the scoring module was not rejected" >&2
  fail=1
fi
[ "$fail" -eq 0 ] && echo "test-check-agnostic: ok"
exit "$fail"
