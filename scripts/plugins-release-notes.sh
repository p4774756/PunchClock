#!/usr/bin/env bash
# #1579 組出固定 plugins Release 的說明文字（純函式，不呼叫 gh，方便測試）。
#
# 用法：
#   scripts/plugins-release-notes.sh <舊說明檔|-> <目前版本檔> [新備註檔]
#   環境變數 PLUGIN_RELEASE_NOTES 有值時視為新備註（優先於第三個參數）。
#   結果印到 stdout。
#
# 說明分成兩區，各用 HTML 註解標記框起來：
#   <!-- recent:start --> … <!-- recent:end -->      「## 最近一次更新」，只有外掛發版（有新備註）才改寫
#   <!-- versions:start --> … <!-- versions:end -->  「## 目前版本」，每次依新的 plugins.json 重新產生
# 沒有新備註時 recent 區原樣保留；舊說明沒有標記時，把「## 最近一次更新」段落自動包進 recent 區。

RECENT_START='<!-- recent:start -->'
RECENT_END='<!-- recent:end -->'
VERSIONS_START='<!-- versions:start -->'
VERSIONS_END='<!-- versions:end -->'
RECENT_HEADING='## 最近一次更新'
VERSIONS_HEADING='## 目前版本'
INTRO='SysHelper 外掛清單（外掛獨立發版用，App 會讀這裡的 `plugins.json`）。'

# 從舊說明取出 recent 區（含標題，不含標記）；沒有就什麼都不印。
extract_recent() {
  local old="$1"
  [[ -f "$old" ]] || return 0
  if grep -qF "$RECENT_START" "$old" && grep -qF "$RECENT_END" "$old"; then
    awk -v s="$RECENT_START" -v e="$RECENT_END" '
      index($0, s) { on = 1; next }
      index($0, e) { on = 0; next }
      on { print }' "$old"
  else
    # 舊格式：從「## 最近一次更新」到下一個「## 」標題前
    awk -v h="$RECENT_HEADING" '
      $0 == h { on = 1; print; next }
      on && /^## / { on = 0 }
      on { print }' "$old"
  fi
}

# 去掉前後空白行
trim_blank() {
  awk '
    { lines[NR] = $0 }
    END {
      s = 1; e = NR
      while (s <= e && lines[s] ~ /^[[:space:]]*$/) s++
      while (e >= s && lines[e] ~ /^[[:space:]]*$/) e--
      for (i = s; i <= e; i++) print lines[i]
    }'
}

build_notes() {
  local old="$1" versions="$2" new_notes="${3:-}"
  local recent=""
  if [[ -n "$new_notes" ]]; then
    recent="$(printf '%s\n\n%s\n' "$RECENT_HEADING" "$new_notes" | trim_blank)"
  else
    recent="$(extract_recent "$old" | trim_blank)"
    # 標記內只剩空白（或只剩標題）視為沒有
    if [[ "$recent" == "$RECENT_HEADING" ]]; then recent=""; fi
  fi

  printf '%s\n\n' "$INTRO"
  if [[ -n "$recent" ]]; then
    printf '%s\n%s\n%s\n\n' "$RECENT_START" "$recent" "$RECENT_END"
  fi
  printf '%s\n%s\n\n%s\n%s\n' "$VERSIONS_START" "$VERSIONS_HEADING" "$(trim_blank < "$versions")" "$VERSIONS_END"
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  set -euo pipefail
  OLD="${1:?舊說明檔或 -}"
  VERSIONS="${2:?目前版本檔}"
  NOTES=""
  if [[ -n "${PLUGIN_RELEASE_NOTES:-}" ]]; then
    NOTES="$PLUGIN_RELEASE_NOTES"
  elif [[ -n "${3:-}" ]]; then
    NOTES="$(cat "$3")"
  fi
  [[ "$OLD" == "-" ]] && OLD=/dev/null
  build_notes "$OLD" "$VERSIONS" "$NOTES"
fi
