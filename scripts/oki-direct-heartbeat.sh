#!/usr/bin/env sh
# Oki 親自在小秘書上開發時的心跳（OKI-225），與四聖獸開發鏈的 dev-heartbeat.sh 分開。
# 伺服器 10 分鐘沒收到心跳就自動隱藏輪班秘書（F 白班 08–20、G 夜班）。
#
# 設定沿用 dev-heartbeat.sh 的設定檔（同一個 DEV_STATUS_TOKEN，不新增 token）：
#   DEV_STATUS_ENV（預設 ~/.punchclock/dev-status.env）
#   只讀設定檔裡的 DEV_STATUS_TOKEN 一行；網址用環境變數 OKI_DIRECT_URL 或 DEV_STATUS_URL，預設正式站。
#
# 子指令：
#   beat|working [備註]  送一次心跳（working 為 beat 別名）
#   stop [#N]            結束指定單號的槽；沒寫單號且沒有其他行程的槽時，才送全域 stop
#   stop --all           全域 stop 並結束本機所有 oki-direct loop
#   loop [備註]         每 OKI_DIRECT_INTERVAL 秒（預設 180）送一次，收到 INT/TERM/HUP 只停自己的單號
#   run [備註] -- 指令…  指令跑的期間保持心跳；結束後再送一次，不立刻 stop
#                       （伺服器 10 分鐘沒新心跳才視為下班；明確 stop 仍立刻結束）
#   queue add [備註]    把 #N 標題登記為排隊中（不啟動心跳）
#   queue remove [備註|#N]  從排隊拿掉
#
# 備註會公開顯示在辦公室小卡。若備註是 #N 或純數字 N，會查 GitHub issue 標題
# 並送出「#N 標題」（最多 80 字，依 N 快取）。查不到或伺服器拒收時退回 #N。

set +e

ENV_FILE="${DEV_STATUS_ENV:-$HOME/.punchclock/dev-status.env}"
DEFAULT_URL="https://ping-pong-server-jbot.onrender.com/api/dev-machines/oki-direct"
INTERVAL="${OKI_DIRECT_INTERVAL:-180}"
ISSUE_REPO="${OKI_DIRECT_ISSUE_REPO:-p4774756/PunchClock}"
TITLE_CACHE_DIR="${OKI_DIRECT_TITLE_CACHE:-$HOME/PunchClock-oki/tmp-oki/issue-title-cache}"
MAX_NOTE_CHARS="${OKI_DIRECT_MAX_NOTE_CHARS:-80}"
TITLE_TIMEOUT="${OKI_DIRECT_TITLE_TIMEOUT:-4}"
TITLE_CACHE_TTL="${OKI_DIRECT_TITLE_CACHE_TTL:-21600}"
SLOT_DIR="${OKI_DIRECT_SLOT_DIR:-$HOME/PunchClock-oki/tmp-oki/direct-slots}"

# 只從設定檔讀 DEV_STATUS_TOKEN 這一行（不 source 整個檔案、不讀其他變數、不印出值）。
# 環境變數已有 DEV_STATUS_TOKEN 時以環境變數為準。
read_token_from_env_file() {
  [ -r "$ENV_FILE" ] || return 0
  line=$(grep -E '^[[:space:]]*(export[[:space:]]+)?DEV_STATUS_TOKEN=' "$ENV_FILE" 2>/dev/null | tail -n 1)
  [ -n "$line" ] || return 0
  val=${line#*DEV_STATUS_TOKEN=}
  val=$(printf '%s' "$val" | sed -e 's/[[:space:]]*$//' -e 's/^"\(.*\)"$/\1/' -e "s/^'\(.*\)'$/\1/")
  DEV_STATUS_TOKEN=$val
  unset line val
}

if [ -z "${DEV_STATUS_TOKEN:-}" ]; then
  read_token_from_env_file
fi

resolve_url() {
  if [ -n "${OKI_DIRECT_URL:-}" ]; then
    printf '%s' "$OKI_DIRECT_URL"
    return
  fi
  case "${DEV_STATUS_URL:-}" in
    */api/dev-machines/heartbeat)
      printf '%s' "${DEV_STATUS_URL%/heartbeat}/oki-direct"
      return
      ;;
  esac
  printf '%s' "$DEFAULT_URL"
}

json_escape() {
  printf '%s' "$1" | sed -e 's/\\/\\\\/g' -e 's/"/\\"/g'
}

queue_add_json() {
  printf '{"op":"queue-add","note":"%s"}' "$(json_escape "$1")"
}

queue_remove_json() {
  printf '{"op":"queue-remove","issue":%s}' "$1"
}

stop_json() {
  if [ -n "${1:-}" ]; then
    printf '{"active":false,"issue":%s}' "$1"
  else
    printf '{"active":false}'
  fi
}

ensure_slot_dir() {
  mkdir -p "$SLOT_DIR" 2>/dev/null || return 1
  chmod 700 "$SLOT_DIR" 2>/dev/null || true
}

register_slot() {
  issue=$1
  [ -n "$issue" ] || return 0
  ensure_slot_dir || return 0
  printf '%s
' "$$" > "$SLOT_DIR/${issue}.slot"
}

unregister_slot() {
  issue=$1
  [ -n "$issue" ] || return 0
  slot="$SLOT_DIR/${issue}.slot"
  [ -f "$slot" ] || return 0
  owner=$(tr -d '[:space:]' < "$slot" 2>/dev/null)
  if [ "$owner" = "$$" ] || [ -z "$owner" ]; then
    rm -f "$slot"
  fi
}

slot_pid_alive() {
  pid=$1
  [ -n "$pid" ] && [ "$pid" -gt 0 ] 2>/dev/null || return 1
  kill -0 "$pid" 2>/dev/null
}

slot_command_matches() {
  pid=$1
  [ -n "$pid" ] && [ "$pid" -gt 0 ] 2>/dev/null || return 1
  cmd=$(ps -p "$pid" -o command= 2>/dev/null)
  [ -n "$cmd" ] && printf '%s' "$cmd" | grep -q 'oki-direct-heartbeat'
}

other_live_slots() {
  except=${1:-}
  [ -d "$SLOT_DIR" ] || return 1
  found=0
  for slot in "$SLOT_DIR"/*.slot; do
    [ -f "$slot" ] || continue
    base=$(basename "$slot" .slot)
    [ "$base" = "$except" ] && continue
    owner=$(tr -d '[:space:]' < "$slot" 2>/dev/null)
    if [ -n "$owner" ] && [ "$owner" != "$$" ] && slot_pid_alive "$owner"; then
      found=1
      break
    fi
    # 死掉的槽檔清掉，避免卡住全域 stop
    if [ -z "$owner" ] || ! slot_pid_alive "$owner"; then
      rm -f "$slot"
    fi
  done
  [ "$found" = 1 ]
}

issue_id_from_note() {
  printf '%s' "$1" | grep -E -x '#?[0-9]+' | tr -d '#'
}

trim_note() {
  python3 -c '
import sys
s = sys.argv[1]
max_n = int(sys.argv[2])
cleaned = []
for ch in s:
    o = ord(ch)
    if ch == "\t" or (o >= 32 and o != 127):
        cleaned.append(ch)
s = "".join(cleaned).strip()
if len(s) > max_n:
    s = s[:max_n]
sys.stdout.write(s)
' "$1" "$MAX_NOTE_CHARS"
}

lookup_issue_title() {
  n=$1
  python3 -c '
import os, subprocess, sys, time
n, repo, cache_dir, ttl, timeout = sys.argv[1], sys.argv[2], sys.argv[3], int(sys.argv[4]), float(sys.argv[5])
path = os.path.join(cache_dir, n)
now = time.time()
if os.path.isfile(path) and now - os.path.getmtime(path) < ttl:
    sys.stdout.write(open(path, encoding="utf-8").read())
    sys.exit(0)
try:
    r = subprocess.run(
        ["gh", "issue", "view", n, "--repo", repo, "--json", "title", "-q", ".title"],
        capture_output=True, text=True, timeout=timeout, check=False,
    )
except Exception:
    sys.exit(1)
title = (r.stdout or "").strip()
if r.returncode != 0 or not title:
    sys.exit(1)
os.makedirs(cache_dir, mode=0o700, exist_ok=True)
tmp = path + ".tmp"
with open(tmp, "w", encoding="utf-8") as f:
    f.write(title)
os.replace(tmp, path)
sys.stdout.write(title)
' "$n" "$ISSUE_REPO" "$TITLE_CACHE_DIR" "$TITLE_CACHE_TTL" "$TITLE_TIMEOUT"
}

# 備註是 #N 或純數字時補上 issue 標題；其他自訂備註原樣（只裁長度）。
expand_note() {
  raw=$1
  id=$(issue_id_from_note "$raw")
  if [ -z "$id" ]; then
    trim_note "$raw"
    return
  fi
  title=$(lookup_issue_title "$id" 2>/dev/null)
  if [ -n "$title" ]; then
    trim_note "#$id $title"
  else
    printf '#%s' "$id"
  fi
}

http_post_reason() {
  code=$1
  case "$code" in
    401) printf '驗證失敗（token 錯誤或未授權）' ;;
    403) printf '拒絕存取' ;;
    503) printf '伺服器未啟用回報' ;;
    000|"") printf '連不上或逾時' ;;
    *) printf 'HTTP %s' "$code" ;;
  esac
}

post() {
  payload=$1
  token="${DEV_STATUS_TOKEN:-}"
  url=$(resolve_url)
  if [ -z "$token" ]; then
    echo "oki-direct: 沒有 DEV_STATUS_TOKEN（設定檔 $ENV_FILE）" >&2
    return 1
  fi
  if [ -n "${OKI_DIRECT_DRY_RUN:-}" ]; then
    printf 'POST %s %s\n' "$url" "$payload"
    return 0
  fi
  http_code=$(printf 'header = "Authorization: Bearer %s"\n' "$token" | curl -sS -K - \
    -o /dev/null -w '%{http_code}' --max-time 10 \
    -H "Content-Type: application/json" -d "$payload" "$url" 2>/dev/null) || http_code="000"
  case "$http_code" in
    200|201|204) return 0 ;;
    *)
      reason=$(http_post_reason "$http_code")
      echo "oki-direct: POST 失敗 http=${http_code:-unknown}（${reason}）" >&2
      return 1
      ;;
  esac
}

post_note() {
  note=$1
  if [ -n "$note" ]; then
    post "{\"active\":true,\"note\":\"$(json_escape "$note")\"}"
  else
    post '{"active":true}'
  fi
}

cmd_beat() {
  raw=$1
  if [ -z "$raw" ]; then
    post '{"active":true}'
    return $?
  fi
  note=$(expand_note "$raw")
  if post_note "$note"; then
    return 0
  fi
  id=$(issue_id_from_note "$raw")
  if [ -n "$id" ] && [ "$note" != "#$id" ]; then
    post_note "#$id"
    return $?
  fi
  return 1
}

cmd_stop_all() {
  [ -d "$SLOT_DIR" ] || true
  for slot in "$SLOT_DIR"/*.slot; do
    [ -f "$slot" ] || continue
    owner=$(tr -d '[:space:]' < "$slot" 2>/dev/null)
    if [ -n "$owner" ] && [ "$owner" != "$$" ] && slot_pid_alive "$owner" && slot_command_matches "$owner"; then
      kill -TERM "$owner" 2>/dev/null
    fi
    rm -f "$slot"
  done
  post '{"active":false}'
  return $?
}

cmd_stop() {
  if [ "$1" = "--all" ]; then
    cmd_stop_all
    return $?
  fi
  raw=$1
  id=""
  if [ -n "$raw" ]; then
    id=$(issue_id_from_note "$raw")
    if [ -z "$id" ]; then
      id=$(printf '%s' "$raw" | sed -n 's/.*#\([0-9][0-9]*\).*/\1/p')
    fi
  fi
  if [ -n "$id" ]; then
    unregister_slot "$id"
    post "$(stop_json "$id")"
    return $?
  fi
  if other_live_slots; then
    echo "oki-direct: 還有其他任務在跑，略過全域 stop" >&2
    return 0
  fi
  post '{"active":false}'
  return $?
}

cmd_queue_add() {
  raw=$1
  if [ -z "$raw" ]; then
    echo "用法：$0 queue add \"#N 標題\"" >&2
    return 2
  fi
  note=$(expand_note "$raw")
  if post "$(queue_add_json "$note")"; then
    return 0
  fi
  id=$(issue_id_from_note "$raw")
  if [ -n "$id" ] && [ "$note" != "#$id" ]; then
    post "$(queue_add_json "#$id")"
    return $?
  fi
  return 1
}

cmd_queue_remove() {
  raw=$1
  if [ -z "$raw" ]; then
    echo "用法：$0 queue remove \"#N\"" >&2
    return 2
  fi
  id=$(issue_id_from_note "$raw")
  if [ -z "$id" ]; then
    # 允許「#1109 標題」這種備註
    id=$(printf '%s' "$raw" | sed -n 's/.*#\([0-9][0-9]*\).*/\1/p')
  fi
  if [ -z "$id" ]; then
    echo "queue remove 需要 #單號" >&2
    return 2
  fi
  post "$(queue_remove_json "$id")"
  return $?
}

cmd_queue() {
  action=$1
  shift
  case "$action" in
    add)
      cmd_queue_add "$1"
      return $?
      ;;
    remove|rm|del)
      cmd_queue_remove "$1"
      return $?
      ;;
    *)
      echo "用法：$0 queue add \"#N 標題\" | queue remove \"#N\"" >&2
      return 2
      ;;
  esac
}

issue_from_arg() {
  raw=$1
  issue=$(issue_id_from_note "$raw")
  if [ -z "$issue" ]; then
    issue=$(printf '%s' "$raw" | sed -n 's/.*#\([0-9][0-9]*\).*/\1/p')
  fi
  printf '%s' "$issue"
}

cmd_loop() {
  note=$1
  loop_issue=$(issue_from_arg "$note")
  register_slot "$loop_issue"

  loop_shutdown() {
    unregister_slot "$loop_issue"
    if [ -n "$loop_issue" ]; then
      post "$(stop_json "$loop_issue")"
    else
      if other_live_slots; then
        :
      else
        post '{"active":false}'
      fi
    fi
  }

  trap 'loop_shutdown; exit 0' INT TERM HUP
  while :; do
    cmd_beat "$note"
    sleep "$INTERVAL" &
    wait $!
  done
}

cmd_run() {
  note=""
  if [ "$1" != "--" ] && [ $# -gt 0 ]; then
    note=$1
    shift
  fi
  [ "$1" = "--" ] && shift
  if [ $# -eq 0 ]; then
    echo "用法：$0 run [備註] -- 指令…" >&2
    return 2
  fi
  run_issue=$(issue_from_arg "$note")
  register_slot "$run_issue"
  # sleep 放背景再 wait，收到 TERM 時能立刻結束（不用等滿一個間隔才 stop）。
  ( sp=""; trap '[ -n "$sp" ] && kill "$sp" 2>/dev/null; exit 0' TERM
    while :; do cmd_beat "$note"; sleep "$INTERVAL" & sp=$!; wait "$sp"; done ) &
  beater=$!
  "$@"
  rc=$?
  kill "$beater" 2>/dev/null
  wait "$beater" 2>/dev/null
  unregister_slot "$run_issue"
  # 不要立刻 stop：讓最後一次心跳留下 10 分鐘上工寬限，避免指令空檔變成「休息中」。
  cmd_beat "$note"
  return $rc
}

sub=$1
[ $# -gt 0 ] && shift
case "$sub" in
  beat|working)
    cmd_beat "$1"
    exit $?
    ;;
  stop)
    cmd_stop "$@"
    exit $?
    ;;
  loop)
    cmd_loop "$1"
    ;;
  run)
    cmd_run "$@"
    exit $?
    ;;
  queue)
    cmd_queue "$@"
    exit $?
    ;;
  json-queue-add)
    queue_add_json "$1"
    exit 0
    ;;
  json-queue-remove)
    queue_remove_json "$1"
    exit 0
    ;;
  json-stop)
    stop_json "$1"
    exit 0
    ;;
  *)
    echo "用法：$0 beat|working [備註] | stop [#N] | stop --all | loop [備註] | run [備註] -- 指令… | queue add \"#N 標題\" | queue remove \"#N\"" >&2
    exit 2
    ;;
esac
