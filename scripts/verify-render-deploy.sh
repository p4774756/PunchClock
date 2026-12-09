#!/usr/bin/env bash
# #1578 確認 Render 對某個 commit 的部署真的上線，且網站回報的版本跟這個 commit 相符。
#
# 用法：
#   RENDER_API_KEY=... scripts/verify-render-deploy.sh <commit-sha> [選項]
#   scripts/verify-render-deploy.sh <commit-sha> --site-only      # 不用 API key，只等網站回報該 commit
#
# 選項（也可用環境變數）：
#   --timeout SEC          整體逾時，預設 1200（VERIFY_TIMEOUT）
#   --interval SEC         輪詢間隔，預設 15（VERIFY_INTERVAL）
#   --appear-timeout SEC   等 Render 建立這個 commit 的部署，預設 420（VERIFY_APPEAR_TIMEOUT）
#   --site-only            略過 Render API，只輪詢網站的 /api/site-version
#
# 環境變數：
#   RENDER_API_KEY         Render API key（--site-only 以外必填；絕不印出）
#   RENDER_SERVICE_ID      預設 srv-d9qofonavr4c7380qdn0
#   SITE_URL               預設 https://ping-pong-server-jbot.onrender.com
#   RENDER_API_BASE        預設 https://api.render.com/v1（測試時指到 mock server）
#   VERIFY_MISSING_DEPLOY  等不到這個 commit 的部署時：skip（預設，印警告後成功結束）或 fail
#
# 流程：Render 部署清單裡找到這個 commit 的部署 → 等狀態變 live（失敗狀態立刻失敗；被後續 commit 取代就改追蹤
#       後續部署）→ curl 首頁、/ping、/api/site-version，commit 必須相符。
# 結束碼：0 成功（或略過）、1 部署失敗／逾時／版本不符、2 用法或設定錯誤。
set -uo pipefail

SHA=""
SITE_ONLY=0
TIMEOUT="${VERIFY_TIMEOUT:-1200}"
INTERVAL="${VERIFY_INTERVAL:-15}"
APPEAR_TIMEOUT="${VERIFY_APPEAR_TIMEOUT:-420}"
MISSING_POLICY="${VERIFY_MISSING_DEPLOY:-skip}"
API_BASE="${RENDER_API_BASE:-https://api.render.com/v1}"
SERVICE_ID="${RENDER_SERVICE_ID:-srv-d9qofonavr4c7380qdn0}"
SITE_URL="${SITE_URL:-https://ping-pong-server-jbot.onrender.com}"
SITE_URL="${SITE_URL%/}"

while [[ $# -gt 0 ]]; do
  case "$1" in
    --timeout) TIMEOUT="${2:?}"; shift 2 ;;
    --interval) INTERVAL="${2:?}"; shift 2 ;;
    --appear-timeout) APPEAR_TIMEOUT="${2:?}"; shift 2 ;;
    --site-only) SITE_ONLY=1; shift ;;
    -h|--help) sed -n '2,28p' "$0"; exit 0 ;;
    -*) echo "不認得的選項：$1" >&2; exit 2 ;;
    *) if [[ -z "$SHA" ]]; then SHA="$1"; shift; else echo "多餘的參數：$1" >&2; exit 2; fi ;;
  esac
done
SHA="$(printf '%s' "$SHA" | tr 'A-F' 'a-f')"
if [[ ! "$SHA" =~ ^[0-9a-f]{7,64}$ ]]; then
  echo "請帶 commit sha（至少 7 碼十六進位）" >&2; exit 2
fi
if [[ $SITE_ONLY -eq 0 && -z "${RENDER_API_KEY:-}" ]]; then
  echo "沒有 RENDER_API_KEY：請設定環境變數，或加 --site-only 只檢查網站版本" >&2; exit 2
fi
command -v jq >/dev/null || { echo "需要 jq" >&2; exit 2; }
command -v curl >/dev/null || { echo "需要 curl" >&2; exit 2; }

START="$(date +%s)"
elapsed() { echo $(( $(date +%s) - START )); }
SUMMARY=()
note() { echo "$*"; SUMMARY+=("$*"); }
fail() {
  echo "::error::$*"
  SUMMARY+=("失敗：$*")
  write_summary
  exit 1
}
write_summary() {
  if [[ -n "${GITHUB_STEP_SUMMARY:-}" ]]; then
    {
      echo "### Render 部署確認"
      echo
      printf -- '- %s\n' "${SUMMARY[@]}"
    } >> "$GITHUB_STEP_SUMMARY"
  fi
}

same_commit() { # 兩個 sha 其中一個是另一個的前綴就算相同（至少 7 碼）
  local a="$1" b="$2"
  [[ ${#a} -ge 7 && ${#b} -ge 7 && ( "$a" == "$b"* || "$b" == "$a"* ) ]]
}

# ---- Render API ----
API_BODY="$(mktemp)"; trap 'rm -f "$API_BODY"' EXIT
api_failures=0
DEPLOYS=""
list_deploys() { # 成功時把標準化後的陣列（最新在前）放進 DEPLOYS（不能用 $(...)，否則 fail 只會結束子 shell）
  local code
  code="$(curl -sS --max-time 30 -o "$API_BODY" -w '%{http_code}' \
    -H "Authorization: Bearer ${RENDER_API_KEY}" -H 'accept: application/json' \
    "${API_BASE}/services/${SERVICE_ID}/deploys?limit=20" 2>/dev/null)" || code=000
  case "$code" in
    200) api_failures=0
         DEPLOYS="$(jq -c '[ .[] | (.deploy // .) ] | sort_by(.createdAt) | reverse' "$API_BODY" 2>/dev/null)" || return 1 ;;
    401|403) fail "Render API 拒絕（HTTP $code）：RENDER_API_KEY 無效或權限不足" ;;
    404) fail "Render 找不到服務 ${SERVICE_ID}（HTTP 404）" ;;
    *) api_failures=$((api_failures + 1))
       if [[ $api_failures -ge 8 ]]; then fail "Render API 連續失敗（最後 HTTP $code）"; fi
       return 1 ;;
  esac
}

pick_mine() { # $1=deploys json $2=target sha → 該 commit 最新的一筆部署
  jq -c --arg sha "$2" '
    [ .[] | (.commit.id // "") as $c | select(($c | length) >= 7)
          | select(($sha | startswith($c)) or ($c | startswith($sha))) ]
    | first // empty' <<<"$1"
}

DEPLOY_ID="-"; LIVE_AT="-"
if [[ $SITE_ONLY -eq 1 ]]; then
  note "略過 Render API（--site-only），只檢查網站版本；目標 commit ${SHA:0:7}"
  TARGET="$SHA"
else
  TARGET="$SHA"
  note "等待 Render 服務 ${SERVICE_ID} 部署 commit ${SHA:0:7}"
  last_status=""
  while :; do
    t="$(elapsed)"
    if [[ $t -ge $TIMEOUT ]]; then fail "逾時（${TIMEOUT} 秒）：部署 ${DEPLOY_ID}（commit ${TARGET:0:7}）狀態 ${last_status:-未知}"; fi
    list_deploys || { sleep "$INTERVAL"; continue; }
    deploys="$DEPLOYS"
    mine="$(pick_mine "$deploys" "$TARGET")"
    if [[ -z "$mine" ]]; then
      if [[ $t -ge $APPEAR_TIMEOUT ]]; then
        msg="Render 在 ${APPEAR_TIMEOUT} 秒內沒有為 commit ${TARGET:0:7} 建立部署（服務的 build filter 可能略過它，或自動部署被關閉）"
        if [[ "$MISSING_POLICY" == "fail" ]]; then fail "$msg"; fi
        echo "::warning::$msg"
        note "略過：$msg"
        write_summary
        exit 0
      fi
      echo "[$t s] 還沒看到 commit ${TARGET:0:7} 的部署，繼續等…"
      sleep "$INTERVAL"; continue
    fi
    DEPLOY_ID="$(jq -r '.id' <<<"$mine")"
    status="$(jq -r '.status' <<<"$mine")"
    if [[ "$status" != "$last_status" ]]; then
      echo "[$t s] 部署 $DEPLOY_ID（commit ${TARGET:0:7}）狀態：$status"
      last_status="$status"
    fi
    case "$status" in
      live)
        LIVE_AT="$(jq -r '.finishedAt // .updatedAt // "-"' <<<"$mine")"
        note "部署 ${DEPLOY_ID} 已 live（完成時間 ${LIVE_AT}）"
        break ;;
      build_failed|update_failed|pre_deploy_failed)
        fail "部署 ${DEPLOY_ID} 失敗：${status}（commit ${TARGET:0:7}）" ;;
      canceled|deactivated)
        created="$(jq -r '.createdAt' <<<"$mine")"
        succ="$(jq -c --arg c "$created" '[ .[] | select(.createdAt > $c) | select(((.commit.id // "") | length) >= 7) ] | last // empty' <<<"$deploys")"
        if [[ -z "$succ" ]]; then fail "部署 ${DEPLOY_ID} 狀態 ${status}，而且沒有後續部署取代它"; fi
        newsha="$(jq -r '.commit.id' <<<"$succ")"
        note "部署 ${DEPLOY_ID} 已 ${status}，被後續 commit ${newsha:0:7} 的部署取代，改追蹤它"
        TARGET="$newsha"; last_status=""
        continue ;;
      *) ;; # created、build_in_progress、update_in_progress、pre_deploy_in_progress：繼續等
    esac
    sleep "$INTERVAL"
  done
fi

# ---- 網站檢查 ----
fetch() { # $1=path → 設定 HTTP_CODE、HTTP_BODY
  HTTP_BODY="$(curl -sS --max-time 60 -w '\n%{http_code}' "${SITE_URL}$1" 2>/dev/null)" || { HTTP_CODE=000; HTTP_BODY=""; return; }
  HTTP_CODE="${HTTP_BODY##*$'\n'}"
  HTTP_BODY="${HTTP_BODY%$'\n'*}"
}

attempt=0
while :; do
  attempt=$((attempt + 1))
  problems=()
  fetch /;               home_code="$HTTP_CODE"
  [[ "$home_code" == 200 ]] || problems+=("首頁 HTTP $home_code")
  fetch /ping;           ping_code="$HTTP_CODE"
  [[ "$ping_code" == 200 && "$HTTP_BODY" == *pong* ]] || problems+=("/ping HTTP $ping_code")
  fetch /api/site-version; ver_code="$HTTP_CODE"; site_commit=""
  if [[ "$ver_code" == 200 ]]; then
    site_commit="$(jq -r '.commit // ""' <<<"$HTTP_BODY" 2>/dev/null)"
    same_commit "$site_commit" "$TARGET" || problems+=("網站回報的 commit「${site_commit:0:7}」與部署 ${TARGET:0:7} 不符")
  else
    problems+=("/api/site-version HTTP $ver_code")
  fi
  if [[ ${#problems[@]} -eq 0 ]]; then
    note "curl 首頁 HTTP ${home_code}、/ping HTTP ${ping_code}、/api/site-version HTTP ${ver_code}，網站 commit ${site_commit:0:7} 與部署相符"
    note "部署 id：${DEPLOY_ID}，live 時間：${LIVE_AT}，總共等了 $(elapsed) 秒"
    write_summary
    exit 0
  fi
  t="$(elapsed)"
  echo "[$t s] 網站檢查第 ${attempt} 次未通過：${problems[*]}"
  if [[ $t -ge $TIMEOUT ]]; then fail "逾時（${TIMEOUT} 秒），網站檢查仍未通過：${problems[*]}"; fi
  sleep "$INTERVAL"
done
