#!/usr/bin/env bash
# #1579／#1602 組出固定 plugins Release 的說明文字（純函式，不呼叫 gh，方便測試）。
#
# 用法：
#   scripts/plugins-release-notes.sh <plugins.json>
#   結果印到 stdout。
#
# 說明完全由 plugins.json 產生（沒有別的狀態），所以主程式發版、外掛發版怎麼交錯都不會互相蓋掉：
#   <!-- notes:start --> … <!-- notes:end -->        「## 各外掛最新更新」：每個外掛各自最新版的說明（plugins.json 的 notes 欄位）
#   <!-- versions:start --> … <!-- versions:end -->  「## 目前版本」：主程式與各外掛版號
# 舊格式（只有一段共用的「## 最近一次更新」）不再沿用；每個外掛的說明改由 plugins-release-notes-from-tags.sh
# 從 plugin-<id>-v<版號> tag 訊息補進 plugins.json。

NOTES_START='<!-- notes:start -->'
NOTES_END='<!-- notes:end -->'
VERSIONS_START='<!-- versions:start -->'
VERSIONS_END='<!-- versions:end -->'
NOTES_HEADING='## 各外掛最新更新'
VERSIONS_HEADING='## 目前版本'
INTRO='SysHelper 外掛清單（外掛獨立發版用，App 會讀這裡的 `plugins.json`）。'

# 每個外掛各自的說明區塊；沒有任何說明就不印。
plugin_sections() {
  jq -r '
    [ .plugins[] | select((.notes // "") != "") ]
    | .[]
    | "### " + (.name // .id) + " v" + .version + "\n\n" + .notes + "\n"' "$1"
}

build_notes() {
  local manifest="$1"
  local sections
  sections="$(plugin_sections "$manifest")"
  printf '%s\n\n' "$INTRO"
  if [[ -n "$sections" ]]; then
    printf '%s\n%s\n\n%s\n%s\n\n' "$NOTES_START" "$NOTES_HEADING" "$sections" "$NOTES_END"
  fi
  printf '%s\n%s\n\n' "$VERSIONS_START" "$VERSIONS_HEADING"
  jq -r '"- 主程式 " + .core.version' "$manifest"
  jq -r '.plugins[] | "- " + (.name // .id) + "（" + .id + "）" + .version' "$manifest"
  printf '%s\n' "$VERSIONS_END"
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  set -euo pipefail
  build_notes "${1:?plugins.json}"
fi
