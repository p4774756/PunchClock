#!/usr/bin/env sh
# Oki 親自在小秘書上開發時的心跳（OKI-225），與四聖獸開發鏈的 dev-heartbeat.sh 分開。
# 伺服器 10 分鐘沒收到心跳就自動隱藏輪班秘書（F 白班 08–20、G 夜班）。
#
# 設定沿用 dev-heartbeat.sh 的設定檔（同一個 DEV_STATUS_TOKEN，不新增 token）：
#   DEV_STATUS_ENV（預設 ~/.punchclock/dev-status.env）
#   只讀設定檔裡的 DEV_STATUS_TOKEN 一行；網址用環境變數 OKI_DIRECT_URL 或 DEV_STATUS_URL，預設正式站。
#
# 子指令：
#   beat [備註]         送一次心跳
#   stop                立即結束（秘書馬上下班）
#   loop [備註]         每 OKI_DIRECT_INTERVAL 秒（預設 180）送一次，收到 INT/TERM 會先 stop
#   run [備註] -- 指令…  指令跑的期間保持心跳，結束後 stop
#
# 備註只允許字母、數字、空白與 ._·:#()+-，最多 24 字，會公開顯示在辦公室泡泡裡。

set +e

ENV_FILE="${DEV_STATUS_ENV:-$HOME/.punchclock/dev-status.env}"
DEFAULT_URL="https://ping-pong-server-jbot.onrender.com/api/dev-machines/oki-direct"
INTERVAL="${OKI_DIRECT_INTERVAL:-180}"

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
    *) echo "oki-direct: POST $url failed http=${http_code:-unknown}" >&2; return 1 ;;
  esac
}

cmd_beat() {
  if [ -n "$1" ]; then
    post "{\"active\":true,\"note\":\"$(json_escape "$1")\"}"
  else
    post '{"active":true}'
  fi
}

cmd_stop() {
  post '{"active":false}'
}

cmd_loop() {
  note=$1
  trap 'cmd_stop; exit 0' INT TERM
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
  # sleep 放背景再 wait，收到 TERM 時能立刻結束（不用等滿一個間隔才 stop）。
  ( sp=""; trap '[ -n "$sp" ] && kill "$sp" 2>/dev/null; exit 0' TERM
    while :; do cmd_beat "$note"; sleep "$INTERVAL" & sp=$!; wait "$sp"; done ) &
  beater=$!
  "$@"
  rc=$?
  kill "$beater" 2>/dev/null
  wait "$beater" 2>/dev/null
  cmd_stop
  return $rc
}

sub=$1
[ $# -gt 0 ] && shift
case "$sub" in
  beat) cmd_beat "$1" ;;
  stop) cmd_stop ;;
  loop) cmd_loop "$1" ;;
  run) cmd_run "$@"; exit $? ;;
  *)
    echo "用法：$0 beat [備註] | stop | loop [備註] | run [備註] -- 指令…" >&2
    exit 2
    ;;
esac
