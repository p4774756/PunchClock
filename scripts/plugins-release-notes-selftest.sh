#!/usr/bin/env bash
# #1579／#1602 plugins-release-notes.sh 與 plugins-release-notes-from-tags.sh 單元測試（純 bash，需要 jq、git，不需要網路或 gh）。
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

# 1. 每個外掛各自一段說明，版本清單照 plugins.json
cat > "$T/m1.json" <<'EOT'
{"schema":1,"core":{"version":"4.4.36"},"plugins":[
 {"id":"quote","name":"行情","version":"1.2.0","notes":"- 行情：選取列看得清楚\n- 行情：修正漲跌色"},
 {"id":"pdf-tagger","name":"PDF 標籤","version":"1.3.0","notes":"- PDF：新增標籤匯出"},
 {"id":"acupoints","name":"穴位查找","version":"1.3.1"}
]}
EOT
build_notes "$T/m1.json" > "$T/o1.md"
has   "各外掛分段：行情標題"          '### 行情 v1.2.0' "$T/o1.md"
has   "各外掛分段：行情第一條"        '- 行情：選取列看得清楚' "$T/o1.md"
has   "各外掛分段：行情第二條"        '- 行情：修正漲跌色' "$T/o1.md"
has   "各外掛分段：PDF 標題"          '### PDF 標籤 v1.3.0' "$T/o1.md"
has   "各外掛分段：PDF 說明"          '- PDF：新增標籤匯出' "$T/o1.md"
hasnt "沒有說明的外掛不出現區塊"      '### 穴位查找' "$T/o1.md"
has   "目前版本：主程式"              '- 主程式 4.4.36' "$T/o1.md"
has   "目前版本：沒說明的外掛也列出"  '- 穴位查找（acupoints）1.3.1' "$T/o1.md"
has   "標記成對"                      "$NOTES_END" "$T/o1.md"
[[ "$(grep -c '^## 目前版本$' "$T/o1.md")" == 1 ]] && ok "目前版本標題只有一個" || bad "目前版本標題重複"

# 2. 沒有任何說明：不產生說明區，仍有目前版本
cat > "$T/m2.json" <<'EOT'
{"schema":1,"core":{"version":"4.4.37"},"plugins":[{"id":"quote","name":"行情","version":"1.2.0"}]}
EOT
build_notes "$T/m2.json" > "$T/o2.md"
hasnt "無說明：不產生說明區"          "$NOTES_START" "$T/o2.md"
has   "無說明：仍有目前版本"          '- 主程式 4.4.37' "$T/o2.md"

# 3. 主程式發版只換 core：說明不受影響、重複執行結果相同
jq '.core.version = "4.4.38"' "$T/m1.json" > "$T/m3.json"
build_notes "$T/m3.json" > "$T/o3.md"
has   "核心發版後：行情說明仍在"      '- 行情：選取列看得清楚' "$T/o3.md"
has   "核心發版後：PDF 說明仍在"      '- PDF：新增標籤匯出' "$T/o3.md"
has   "核心發版後：核心版號更新"      '- 主程式 4.4.38' "$T/o3.md"
build_notes "$T/m3.json" > "$T/o3b.md"
cmp -s "$T/o3.md" "$T/o3b.md" && ok "重複執行結果相同" || bad "重複執行結果不同"

# 4. CLI
bash "$DIR/plugins-release-notes.sh" "$T/m1.json" > "$T/o4.md"
has   "CLI：輸出說明"                 '### 行情 v1.2.0' "$T/o4.md"

# 5. 從 tag 訊息整理說明（舊格式自動轉換）
R="$T/repo"
git init -q "$R"
git -C "$R" -c user.name=t -c user.email=t@example.com commit -q --allow-empty -m init
GIT=(git -C "$R" -c user.name=t -c user.email=t@example.com)
"${GIT[@]}" tag -a plugin-quote-v1.2.0 -m "$(printf '%s\n' '- 行情：選取列看得清楚' '- 行情：修正漲跌色')"
"${GIT[@]}" tag -a plugin-pdf-tagger-v1.3.0 -m '- PDF：新增標籤匯出'
"${GIT[@]}" tag plugin-light-v1.0.0          # 輕量 tag 不算
"${GIT[@]}" tag -a v4.4.36 -m '- 主程式發版'   # 非外掛 tag 不算
"${GIT[@]}" tag -a plugin-bad-vx -m '- 格式不對'
bash "$DIR/plugins-release-notes-from-tags.sh" "$T/tagnotes" "$R" 2> "$T/tags.err"
[[ -f "$T/tagnotes/quote@1.2.0.md" ]] && ok "tag：行情說明檔" || bad "tag：缺行情說明檔"
[[ -f "$T/tagnotes/pdf-tagger@1.3.0.md" ]] && ok "tag：PDF 說明檔（id 含連字號）" || bad "tag：缺 PDF 說明檔"
[[ ! -e "$T/tagnotes/light@1.0.0.md" ]] && ok "tag：輕量 tag 略過" || bad "tag：不該處理輕量 tag"
[[ "$(ls "$T/tagnotes" | wc -l)" == 2 ]] && ok "tag：只有外掛 annotated tag" || bad "tag：多了不該有的檔 $(ls "$T/tagnotes")"
has   "tag：內容"                     '- 行情：修正漲跌色' "$T/tagnotes/quote@1.2.0.md"

exit $FAIL
