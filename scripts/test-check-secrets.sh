#!/usr/bin/env bash
# Self-test for check-secrets.sh: a literal key must fail, env references and placeholders pass.
set -u
here="$(cd "$(dirname "$0")" && pwd)"
tmp="$(mktemp -d)"
trap 'rm -rf "$tmp"' EXIT

mkf() { # dir, file name, content
  mkdir -p "$1" && git -C "$1" init -q && printf '%s\n' "$3" >"$1/$2" && git -C "$1" add -- "$2"
}
mk() { mkf "$1" app.yml "$2"; }
# The words are split so this file does not trip the scan itself.
A='api'; V='abcd1234efgh5678'
mk "$tmp/bad" "$A-key: $V"
mk "$tmp/url" "url: https://host/v1/x?${A}key=$V"
mk "$tmp/good" "$A-key: \${PROVIDER_API_KEY:}"
mk "$tmp/place" "$A-key: changeme-example-0000"
mk "$tmp/empty" "$A-key:"
U='123e4567-e89b-12d3-a456-426614174000'
mk "$tmp/uuid" "$A-key: $U"
mk "$tmp/late" "$(for i in $(seq 1 1200); do echo "# filler $i"; done; echo "$A-key=$U")"

mkf "$tmp/colon" "a:b.txt" "$A-key: $V"
mkf "$tmp/pathword" "placeholder-notes.txt" "$A-key: $V"
mk "$tmp/tailword" "$A-key: $V # not a placeholder"

fail=0
for d in bad url uuid late colon pathword tailword; do
  "$here/check-secrets.sh" "$tmp/$d" >/dev/null 2>&1 && { echo "test-check-secrets: FAIL, $d accepted" >&2; fail=1; }
done
for d in good place empty; do
  "$here/check-secrets.sh" "$tmp/$d" >/dev/null 2>&1 || { echo "test-check-secrets: FAIL, $d rejected" >&2; fail=1; }
done
out="$("$here/check-secrets.sh" "$tmp/bad" 2>&1 || true)"
case "$out" in *"$V"*) echo "test-check-secrets: FAIL, the key was printed" >&2; fail=1;; esac
for d in uuid late; do
  out="$("$here/check-secrets.sh" "$tmp/$d" 2>&1 || true)"
  case "$out" in
    *"123e"*|*"4567"*|*"e89b"*|*"4140"*|*"6141"*|*"$U"*) echo "test-check-secrets: FAIL, $d printed part of the key" >&2; fail=1;;
  esac
  case "$out" in *"app.yml:"*) ;; *) echo "test-check-secrets: FAIL, $d did not name file:line" >&2; fail=1;; esac
done
# A path with ':' must neither leak the key nor lose the file name; the word placeholder in a path or
# elsewhere on the line does not hide a real key.
out="$("$here/check-secrets.sh" "$tmp/colon" 2>&1 || true)"
case "$out" in *"$V"*|*"abcd"*|*"5678"*) echo "test-check-secrets: FAIL, colon path printed the key" >&2; fail=1;; esac
case "$out" in *"a:b.txt:1"*) ;; *) echo "test-check-secrets: FAIL, colon path not named" >&2; fail=1;; esac
out="$("$here/check-secrets.sh" "$tmp/pathword" 2>&1 || true)"
case "$out" in *"placeholder-notes.txt:1"*) ;; *) echo "test-check-secrets: FAIL, placeholder path not named" >&2; fail=1;; esac
case "$("$here/check-secrets.sh" "$tmp/late" 2>&1 || true)" in *"app.yml:1201"*) ;; *) echo "test-check-secrets: FAIL, late line not named" >&2; fail=1;; esac
[ "$fail" -eq 0 ] && echo "test-check-secrets: ok"
exit "$fail"
