#!/usr/bin/env bash
# #1579 plugins-release-notes.sh 單元測試（純 bash，不需要網路或 gh）。
set -uo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=plugins-release-notes.sh
source "$DIR/plugins-release-notes.sh"

T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
FAIL=0
ok()   { echo "ok   - $1"; }
bad()  { echo "FAIL - $1" >&2; FAIL=1; }
has()  { grep -qF -- "$2" "$3" && ok "$1" || { bad "$1（缺：$2）"; sed 's/^/    | /' "$3" >&2; }; }
hasnt(){ grep -qF -- "$2" "$3" && { bad "$1（不該有：$2）"; sed 's/^/    | /' "$3" >&2; } || ok "$1"; }

printf '%s\n' '- 主程式 4.4.36' '- 行情（quote）1.1.2' > "$T/versions.md"

# 1. 有新備註：寫入 recent 區，舊的 recent 內容被取代
printf '%s\n' "$RECENT_START" '## 最近一次更新' '' '- 舊的更新' "$RECENT_END" > "$T/old-marked.md"
build_notes "$T/old-marked.md" "$T/versions.md" '- 新的更新' > "$T/o1.md"
has   "新備註：寫入新內容"        '- 新的更新' "$T/o1.md"
hasnt "新備註：取代舊內容"        '- 舊的更新' "$T/o1.md"
has   "新備註：標記成對"          "$RECENT_END" "$T/o1.md"
has   "新備註：目前版本重新產生"  '- 行情（quote）1.1.2' "$T/o1.md"

# 2. 無新備註：recent 區原樣保留，versions 區換新
printf '%s\n' "$INTRO" '' "$RECENT_START" '## 最近一次更新' '' '- 外掛更新甲' '- 外掛更新乙' "$RECENT_END" '' \
  "$VERSIONS_START" '## 目前版本' '' '- 主程式 4.4.35' '- 行情（quote）1.1.1' "$VERSIONS_END" > "$T/old2.md"
build_notes "$T/old2.md" "$T/versions.md" '' > "$T/o2.md"
has   "無備註：保留甲"            '- 外掛更新甲' "$T/o2.md"
has   "無備註：保留乙"            '- 外掛更新乙' "$T/o2.md"
has   "無備註：版本更新"          '- 主程式 4.4.36' "$T/o2.md"
hasnt "無備註：舊版本被換掉"      '- 主程式 4.4.35' "$T/o2.md"
# 冪等：再跑一次內容不變
build_notes "$T/o2.md" "$T/versions.md" '' > "$T/o2b.md"
cmp -s "$T/o2.md" "$T/o2b.md" && ok "無備註：重複執行結果相同" || { bad "無備註：重複執行結果不同"; diff "$T/o2.md" "$T/o2b.md" >&2; }

# 3. 舊格式（沒有標記）：把「## 最近一次更新」段落包進 recent 區，不遺失
cat > "$T/old3.md" <<'EOT'
SysHelper 外掛清單（外掛獨立發版用，App 會讀這裡的 `plugins.json`）。

## 最近一次更新

- 行情 1.1.1：選取列看得清楚
- 主程式 4.4.35：主題修正

## 目前版本

- 主程式 4.4.35
- 行情（quote）1.1.1
EOT
build_notes "$T/old3.md" "$T/versions.md" '' > "$T/o3.md"
has   "舊格式：保留第一條"        '- 行情 1.1.1：選取列看得清楚' "$T/o3.md"
has   "舊格式：保留第二條"        '- 主程式 4.4.35：主題修正' "$T/o3.md"
has   "舊格式：加上 recent 標記"  "$RECENT_START" "$T/o3.md"
hasnt "舊格式：舊版本清單不混入 recent" '- 行情（quote）1.1.1' "$T/o3.md"
has   "舊格式：版本已更新"        '- 行情（quote）1.1.2' "$T/o3.md"
# 目前版本標題只出現一次
[[ "$(grep -c '^## 目前版本$' "$T/o3.md")" == 1 ]] && ok "舊格式：目前版本標題只有一個" || bad "舊格式：目前版本標題重複"
[[ "$(grep -c '^## 最近一次更新$' "$T/o3.md")" == 1 ]] && ok "舊格式：最近一次更新標題只有一個" || bad "舊格式：最近一次更新標題重複"
# 舊格式 + 新備註：以新備註為準
build_notes "$T/old3.md" "$T/versions.md" '- 全新' > "$T/o3b.md"
has   "舊格式＋新備註：新內容"    '- 全新' "$T/o3b.md"
hasnt "舊格式＋新備註：舊內容移除" '選取列看得清楚' "$T/o3b.md"

# 4. 空說明 / 檔案不存在
: > "$T/empty.md"
build_notes "$T/empty.md" "$T/versions.md" '' > "$T/o4.md"
hasnt "空說明＋無備註：不產生 recent 區" "$RECENT_START" "$T/o4.md"
has   "空說明＋無備註：仍有目前版本"     '## 目前版本' "$T/o4.md"
build_notes "$T/empty.md" "$T/versions.md" '- 第一次' > "$T/o4b.md"
has   "空說明＋新備註：有 recent 區"     '- 第一次' "$T/o4b.md"
build_notes /nonexistent "$T/versions.md" '' > "$T/o4c.md"
hasnt "檔案不存在：不產生 recent 區"     "$RECENT_START" "$T/o4c.md"

# 5. 先外掛模式、再核心模式（同一份說明走兩次）
build_notes "$T/empty.md" "$T/versions.md" '- 外掛發版備註' > "$T/s1.md"
printf '%s\n' '- 主程式 4.4.37' '- 行情（quote）1.1.2' > "$T/versions2.md"
build_notes "$T/s1.md" "$T/versions2.md" '' > "$T/s2.md"
has   "兩段式：核心發版後備註仍在" '- 外掛發版備註' "$T/s2.md"
has   "兩段式：核心發版後版本正確" '- 主程式 4.4.37' "$T/s2.md"

# 6. CLI：環境變數 PLUGIN_RELEASE_NOTES 與舊檔 -
PLUGIN_RELEASE_NOTES='- 來自環境變數' bash "$DIR/plugins-release-notes.sh" - "$T/versions.md" > "$T/o6.md"
has   "CLI：環境變數備註"          '- 來自環境變數' "$T/o6.md"
env -u PLUGIN_RELEASE_NOTES bash "$DIR/plugins-release-notes.sh" "$T/old2.md" "$T/versions.md" > "$T/o6b.md"
has   "CLI：無環境變數保留舊備註"  '- 外掛更新甲' "$T/o6b.md"

exit $FAIL
