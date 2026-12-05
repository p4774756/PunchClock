#!/usr/bin/env sh
# oki-direct-heartbeat 的 JSON 組裝自測（無網路、無 token）

set -e

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname "$0")" && pwd)
SCRIPT="$SCRIPT_DIR/oki-direct-heartbeat.sh"

fail() {
  echo "FAIL: $1" >&2
  exit 1
}

assert_eq() {
  got=$1
  want=$2
  label=$3
  if [ "$got" != "$want" ]; then
    fail "$label: got '$got', want '$want'"
  fi
}

assert_json() {
  payload=$1
  label=$2
  python3 -c 'import json,sys; json.loads(sys.argv[1])' "$payload" || fail "$label: invalid JSON: $payload"
}

add=$(sh "$SCRIPT" json-queue-add '#1106 加速第一次上樓')
assert_json "$add" "queue-add plain"
assert_eq "$add" '{"op":"queue-add","note":"#1106 加速第一次上樓"}' "queue-add payload"

quoted=$(sh "$SCRIPT" json-queue-add '說 "hi" 與 \path')
assert_json "$quoted" "queue-add escaped"
assert_eq "$quoted" '{"op":"queue-add","note":"說 \"hi\" 與 \\path"}' "queue-add escapes quote and backslash"

rm_payload=$(sh "$SCRIPT" json-queue-remove '1106')
assert_json "$rm_payload" "queue-remove"
assert_eq "$rm_payload" '{"op":"queue-remove","issue":1106}' "queue-remove payload"

# 回歸：實際送出路徑必須用 queue_*_json，不能再寫破掉的 "\"{\"op\":" 字面值。
if grep -E 'post +\"\{\"op\":' "$SCRIPT" >/dev/null 2>&1; then
  fail 'script still contains unescaped queue JSON literals'
fi
grep -q 'post "$(queue_add_json "$note")"' "$SCRIPT" || fail 'queue add does not post queue_add_json'
grep -q 'post "$(queue_remove_json "$id")"' "$SCRIPT" || fail 'queue remove does not post queue_remove_json'

stop_all=$(sh "$SCRIPT" json-stop)
assert_json "$stop_all" "stop global"
assert_eq "$stop_all" '{"active":false}' "stop global payload"

stop_one=$(sh "$SCRIPT" json-stop '1150')
assert_json "$stop_one" "stop issue"
assert_eq "$stop_one" '{"active":false,"issue":1150}' "stop issue payload"

grep -q 'other_live_slots' "$SCRIPT" || fail 'script missing other_live_slots guard'
grep -q 'register_slot' "$SCRIPT" || fail 'script missing register_slot'
grep -q 'unregister_slot "$run_issue"' "$SCRIPT" || fail 'run does not unregister its slot'
grep -q 'beat|working)' "$SCRIPT" || fail 'working alias missing'
grep -q 'cmd_stop "\$@"' "$SCRIPT" || fail 'stop must pass arguments to cmd_stop'
grep -q 'stop --all' "$SCRIPT" || fail 'stop --all missing'
grep -q 'unregister_slot "\$loop_issue"' "$SCRIPT" || fail 'loop must unregister its slot'
grep -q 'INT TERM HUP' "$SCRIPT" || fail 'loop trap must include HUP'
if grep -E 'cmd_run\(\)' -A30 "$SCRIPT" | grep -E '^[[:space:]]*cmd_stop' >/dev/null 2>&1; then
  fail 'cmd_run should not call cmd_stop at the end'
fi

SELFTEST_SLOT=$(mktemp -d "${TMPDIR:-/tmp}/oki-slot-selftest.XXXXXX")
trap 'rm -rf "$SELFTEST_SLOT"' EXIT
export DEV_STATUS_TOKEN=selftest-fake-token
export OKI_DIRECT_DRY_RUN=1
export OKI_DIRECT_SLOT_DIR="$SELFTEST_SLOT"

out=$(sh "$SCRIPT" stop '#1431' 2>&1)
echo "$out" | grep -q '{"active":false,"issue":1431}' || fail "stop '#N' dry-run payload: $out"

out=$(sh "$SCRIPT" working '#99' 2>&1)
echo "$out" | grep -q '"active":true' || fail "working dry-run must send beat: $out"

# loop 被 TERM 時只送自己單號的 stop
loop_out=$(mktemp "${TMPDIR:-/tmp}/oki-loop-out.XXXXXX")
sh "$SCRIPT" loop '#2244' >"$loop_out" 2>&1 &
loop_pid=$!
sleep 1
kill -TERM "$loop_pid" 2>/dev/null || true
wait "$loop_pid" 2>/dev/null || true
loop_body=$(cat "$loop_out")
rm -f "$loop_out"
echo "$loop_body" | grep -q '{"active":false,"issue":2244}' || fail "loop TERM must stop issue 2244: $loop_body"
if echo "$loop_body" | grep -q '{"active":false}$'; then
  fail "loop TERM must not send global stop when issue known: $loop_body"
fi

out=$(sh "$SCRIPT" stop --all 2>&1)
echo "$out" | grep -q '{"active":false}' || fail "stop --all must send global stop: $out"
if echo "$out" | grep -q '"issue"'; then
  fail "stop --all must not include issue in payload: $out"
fi

# 非 2xx：本機假伺服器
http_err_dir=$(mktemp -d "${TMPDIR:-/tmp}/oki-http-err.XXXXXX")
cat > "$http_err_dir/handler.py" <<'PY'
import json
import sys
from http.server import BaseHTTPRequestHandler, HTTPServer

port = int(sys.argv[1])
code = int(sys.argv[2])

class H(BaseHTTPRequestHandler):
    def do_POST(self):
        _ = self.rfile.read(int(self.headers.get("Content-Length", "0") or 0))
        self.send_response(code)
        self.end_headers()
    def log_message(self, *_args):
        pass

HTTPServer(("127.0.0.1", port), H).serve_forever()
PY

pick_port() {
  python3 -c 'import socket; s=socket.socket(); s.bind(("127.0.0.1",0)); print(s.getsockname()[1]); s.close()'
}

unset OKI_DIRECT_DRY_RUN
for want_code in 401 503; do
  srv_port=$(pick_port)
  python3 "$http_err_dir/handler.py" "$srv_port" "$want_code" >/dev/null 2>&1 &
  srv_pid=$!
  ready=0
  i=0
  while [ "$i" -lt 20 ]; do
    if python3 -c "import socket; s=socket.create_connection(('127.0.0.1', int('${srv_port}')), 0.2); s.close()" 2>/dev/null; then
      ready=1
      break
    fi
    i=$((i + 1))
    sleep 0.1
  done
  [ "$ready" = 1 ] || fail "fake server did not start on port $srv_port"
  export OKI_DIRECT_URL="http://127.0.0.1:${srv_port}/api/dev-machines/oki-direct"
  err_out=$(sh "$SCRIPT" beat 2>&1) && rc=0 || rc=$?
  kill "$srv_pid" 2>/dev/null
  wait "$srv_pid" 2>/dev/null || true
  [ "$rc" -ne 0 ] || fail "beat must fail on http $want_code"
  echo "$err_out" | grep -q "http=$want_code" || fail "stderr must mention http=$want_code: $err_out"
done
rm -rf "$http_err_dir"

echo "oki-direct-heartbeat-selftest: ok"
