#!/usr/bin/env bash
# Render 自動部署的後備：main 改到 server 相關檔案，但網站 /api/site-version 在等待時間內仍不是這個 commit
# （例如 Render 的 checksPass 沒觸發部署）時，呼叫 RENDER_DEPLOY_HOOK_URL 觸發一次部署。
# 沒設定 RENDER_DEPLOY_HOOK_URL 就只印提示並成功結束，不影響原本的部署確認。
#
# 用法：scripts/render-deploy-hook-fallback.sh <commit-sha>
# 環境變數：
#   RENDER_DEPLOY_HOOK_URL  Render 服務的 Deploy Hook（絕不印出）
#   SITE_URL                預設 https://ping-pong-server-jbot.onrender.com
#   HOOK_WAIT_SEC           先等網站變成這個 commit 的秒數，預設 180
#   HOOK_INTERVAL_SEC       輪詢間隔，預設 15
set -uo pipefail

SHA="$(printf '%s' "${1:-}" | tr 'A-F' 'a-f')"
if [[ ! "$SHA" =~ ^[0-9a-f]{7,64}$ ]]; then
  echo "請帶 commit sha" >&2; exit 2
fi
SITE_URL="${SITE_URL:-https://ping-pong-server-jbot.onrender.com}"
SITE_URL="${SITE_URL%/}"
WAIT="${HOOK_WAIT_SEC:-180}"
INTERVAL="${HOOK_INTERVAL_SEC:-15}"

same_commit() {
  local a="$1" b="$2"
  [[ ${#a} -ge 7 && ${#b} -ge 7 && ( "$a" == "$b"* || "$b" == "$a"* ) ]]
}

site_commit() {
  curl -sS --max-time 30 "$SITE_URL/api/site-version" 2>/dev/null | jq -r '.commit // ""' 2>/dev/null || true
}

start=$(date +%s)
while :; do
  cur="$(site_commit)"
  if same_commit "$cur" "$SHA"; then
    echo "網站已經是 commit ${SHA:0:7}，不用觸發 Deploy Hook"
    exit 0
  fi
  t=$(( $(date +%s) - start ))
  if [[ $t -ge $WAIT ]]; then break; fi
  echo "[$t s] 網站 commit「${cur:0:7}」還不是 ${SHA:0:7}，繼續等…"
  sleep "$INTERVAL"
done

if [[ -z "${RENDER_DEPLOY_HOOK_URL:-}" ]]; then
  echo "::notice::網站在 ${WAIT} 秒內沒有變成 commit ${SHA:0:7}；沒有設定 secret RENDER_DEPLOY_HOOK_URL，不自動觸發 Render 部署"
  exit 0
fi

code="$(curl -sS --max-time 30 -o /dev/null -w '%{http_code}' -X POST "$RENDER_DEPLOY_HOOK_URL" 2>/dev/null)" || code=000
if [[ "$code" =~ ^2 ]]; then
  echo "已呼叫 Render Deploy Hook 觸發部署（HTTP $code）"
else
  echo "::warning::呼叫 Render Deploy Hook 失敗（HTTP $code），交給後面的部署確認判斷"
fi
exit 0
