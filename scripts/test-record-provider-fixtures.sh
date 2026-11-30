#!/usr/bin/env bash
# Self-test for record-provider-fixtures.sh against a local stub server (no network, no real key):
# account fields and the key are stripped; a response that echoes the key saves nothing and fails.
set -u
here="$(cd "$(dirname "$0")" && pwd)"
tmp="$(mktemp -d)"
trap 'kill "${pid:-0}" 2>/dev/null; wait "${pid:-0}" 2>/dev/null; rm -rf "$tmp"' EXIT
SENTINEL="SENTINEL-key-0123456789"

cat >"$tmp/stub.py" <<'PY'
import json, sys
from http.server import BaseHTTPRequestHandler, HTTPServer
from urllib.parse import urlparse, parse_qs
leak = sys.argv[2] == "leak"
class H(BaseHTTPRequestHandler):
    def log_message(self, *a): pass
    def do_GET(self):
        u = urlparse(self.path); q = parse_qs(u.query)
        key = q.get("apikey", [""])[0]
        info = {"hitsToday": 3, "hitsLimit": 100, "credits": 0}
        if u.path.endswith("/matches"):
            body = {"apikey": key, "status": "success", "info": info, "data": [
                {"id": "m-done", "name": "A v B", "matchType": "t20", "matchEnded": True},
                {"id": "m-open", "name": "C v D", "matchType": "t20", "matchEnded": False}]}
        else:
            name = ("echo " + key) if leak else "A v B"
            body = {"apikey": key, "status": "success", "info": info,
                    "data": {"id": q.get("id", [""])[0], "name": name, "scorecard": []}}
        raw = json.dumps(body).encode()
        self.send_response(200); self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw))); self.end_headers(); self.wfile.write(raw)
srv = HTTPServer(("127.0.0.1", 0), H)
open(sys.argv[1], "w").write(str(srv.server_port))
srv.serve_forever()
PY

run_stub() { # mode
  rm -f "$tmp/port"
  python3 -I "$tmp/stub.py" "$tmp/port" "$1" &
  pid=$!
  for _ in $(seq 1 50); do [ -s "$tmp/port" ] && break; sleep 0.1; done
  port="$(cat "$tmp/port")"
}

fail=0
run_stub clean
CRICKETDATA_API_KEY="$SENTINEL" CRICKETDATA_BASE_URL="http://127.0.0.1:$port/v1" \
  "$here/record-provider-fixtures.sh" "$tmp/out" >/dev/null 2>&1 || { echo "FAIL: clean run failed" >&2; fail=1; }
for f in fixtures.json scorecard-completed.json scorecard-not-completed.json; do
  [ -s "$tmp/out/$f" ] || { echo "FAIL: $f not saved" >&2; fail=1; }
done
if grep -rqE "$SENTINEL|hitsToday|apikey" "$tmp/out" 2>/dev/null; then echo "FAIL: key or account field kept" >&2; fail=1; fi
kill "$pid" 2>/dev/null; wait "$pid" 2>/dev/null

run_stub leak
if CRICKETDATA_API_KEY="$SENTINEL" CRICKETDATA_BASE_URL="http://127.0.0.1:$port/v1" \
  "$here/record-provider-fixtures.sh" "$tmp/leaky" >/dev/null 2>&1; then
  echo "FAIL: a response holding the key was accepted" >&2; fail=1
fi
[ -e "$tmp/leaky" ] && { echo "FAIL: files saved despite the key" >&2; fail=1; }

if CRICKETDATA_API_KEY="" "$here/record-provider-fixtures.sh" "$tmp/none" >/dev/null 2>&1; then
  echo "FAIL: ran without a key" >&2; fail=1
fi
[ "$fail" -eq 0 ] && echo "test-record-provider-fixtures: ok"
exit "$fail"
