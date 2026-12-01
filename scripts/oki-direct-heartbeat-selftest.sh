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
if grep -E 'cmd_run\(\)' -A80 "$SCRIPT" | grep -E '^[[:space:]]*cmd_stop' >/dev/null 2>&1; then
  fail 'cmd_run should not call cmd_stop at the end'
fi

echo "oki-direct-heartbeat-selftest: ok"
