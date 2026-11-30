#!/usr/bin/env bash
# Fails if a tracked or new file holds a literal provider key: `api-key`, `api_key` or `apikey` set to a
# value of 8 or more letters and digits (a ${ENV} reference, an empty value and the words
# changeme, placeholder or redacted are fine). Scans the tracked and new files of the repository, or of
# the directory given as the first argument.
set -u
cd "${1:-$(dirname "$0")/..}"

PATTERN='api[-_]?key[[:space:]]*[:=][[:space:]]*["'"'"']?[A-Za-z0-9]{8,}'
# Each file is scanned on its own, so a path (even one holding ':' or the word placeholder) is never
# parsed or filtered. Only the matched text is checked for the harmless words, never the path, and
# nothing but file:line is ever printed: a key must not reach a CI log.
hits=""
while IFS= read -r -d '' f; do
  lines=$(grep -noIEi -e "$PATTERN" -- "$f" 2>/dev/null |
    grep -viE '(changeme|placeholder|redacted)' | cut -d: -f1 || true)
  for n in $lines; do hits+="$f:$n: literal provider key"$'\n'; done
done < <(git ls-files -co --exclude-standard -z)
if [ -n "$hits" ]; then
  printf '%s' "$hits" >&2
  echo "check-secrets: a literal provider key is committed; use an environment variable" >&2
  exit 1
fi
echo "check-secrets: ok"
