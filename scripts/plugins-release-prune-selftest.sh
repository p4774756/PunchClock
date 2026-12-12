#!/usr/bin/env bash
# #1745 plugins-release-prune.sh 單元測試（純 bash，需要 jq，不需要網路）。
set -uo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=plugins-release-prune.sh
source "$DIR/plugins-release-prune.sh"

T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
FAIL=0
ok()  { echo "ok   - $1"; }
bad() { echo "FAIL - $1" >&2; FAIL=1; }
B="https://example.test/releases/download/plugins/"

cat > "$T/m.json" <<EOT
{"core":{"version":"4.5.0"},"plugins":[
 {"id":"quote","version":"1.5.0","url":"${B}syshelper-plugin-quote-1.5.0.jar"},
 {"id":"schedule","version":"1.2.0","url":"${B}syshelper-plugin-timer-1.2.0.jar"},
 {"id":"pdf-tagger","version":"1.3.0","url":"https://example.test/releases/download/v4.5.0/syshelper-plugin-pdf-tagger.jar"},
 {"id":"git-tools","version":"1.6.5","url":"${B}syshelper-plugin-git-tools-1.6.5.jar"},
 {"id":"classicgames","version":"1.4.0","url":"${B}syshelper-plugin-classicgames-1.4.0.jar"}
]}
EOT

ASSETS=(plugins.json
  syshelper-plugin-quote-1.0.0.jar syshelper-plugin-quote-1.1.0.jar syshelper-plugin-quote-1.1.1.jar
  syshelper-plugin-quote-1.3.0.jar syshelper-plugin-quote-1.4.0.jar syshelper-plugin-quote-1.5.0.jar
  syshelper-plugin-timer-1.1.0.jar syshelper-plugin-timer-1.2.0.jar
  syshelper-plugin-pdf-tagger-1.2.0.jar
  syshelper-plugin-git-tools-1.6.3.jar syshelper-plugin-git-tools-1.6.4.jar syshelper-plugin-git-tools-1.6.5.jar
  syshelper-plugin-git-tools-1.10.0.jar
  syshelper-plugin-classicgames-1.4.0.jar
  syshelper-plugin-gzdoom-1.0.0.jar)

got="$(prune_candidates "$T/m.json" 3 "$B" "${ASSETS[@]}")"
has() { grep -qx -- "$1" <<<"$got"; }

has syshelper-plugin-quote-1.0.0.jar && has syshelper-plugin-quote-1.1.0.jar && has syshelper-plugin-quote-1.1.1.jar \
  && ok "活躍外掛只留最新 3 版（quote 刪最舊的三個）" || bad "quote 舊版沒被選進清理"
{ has syshelper-plugin-quote-1.3.0.jar || has syshelper-plugin-quote-1.4.0.jar || has syshelper-plugin-quote-1.5.0.jar; } \
  && bad "quote 最新 3 版被誤刪" || ok "quote 最新 3 版保留"
has syshelper-plugin-timer-1.1.0.jar && ok "舊命名的 timer 只留清單引用的檔案（1.1.0 刪除）" || bad "timer-1.1.0 沒被清理"
has syshelper-plugin-timer-1.2.0.jar && bad "清單引用的 timer-1.2.0 被誤刪" || ok "清單引用的 timer-1.2.0 保留"
has syshelper-plugin-gzdoom-1.0.0.jar && ok "已退役外掛的 jar 刪除" || bad "gzdoom jar 沒被清理"
has syshelper-plugin-pdf-tagger-1.2.0.jar && bad "pdf-tagger 只有一版，不該刪" || ok "活躍外掛不足 3 版全保留"
has plugins.json && bad "plugins.json 被選進清理" || ok "plugins.json 不碰"
{ has syshelper-plugin-git-tools-1.6.4.jar || has syshelper-plugin-git-tools-1.6.5.jar || has syshelper-plugin-git-tools-1.10.0.jar; } \
  && bad "git-tools 較新的三版被誤刪" || ok "git-tools 較新的三版保留"
has syshelper-plugin-git-tools-1.6.3.jar && ok "版號用語意排序（1.10.0 > 1.6.5）" || bad "git-tools 版本排序不對"

# 絕不刪清單引用的檔案：就算它是最舊的版本
cat > "$T/m2.json" <<EOT
{"core":{"version":"4.5.0"},"plugins":[
 {"id":"quote","version":"1.0.0","url":"${B}syshelper-plugin-quote-1.0.0.jar"}
]}
EOT
got="$(prune_candidates "$T/m2.json" 3 "$B" "${ASSETS[@]}")"
has syshelper-plugin-quote-1.0.0.jar && bad "清單引用的舊版被刪" || ok "清單引用的檔案即使最舊也保留"
has syshelper-plugin-quote-1.1.0.jar && ok "超出保留數的其他舊版仍被清" || bad "quote 1.1.0 沒被清"

# --keep 1
got="$(prune_candidates "$T/m.json" 1 "$B" "${ASSETS[@]}")"
has syshelper-plugin-quote-1.4.0.jar && ! has syshelper-plugin-quote-1.5.0.jar && ok "--keep 1 只留最新一版" || bad "keep 1 結果不對"

# 沒有可清理時輸出為空
got="$(prune_candidates "$T/m.json" 3 "$B" plugins.json syshelper-plugin-quote-1.5.0.jar)"
[[ -z "$got" ]] && ok "沒有多餘 jar 時不輸出" || bad "不該有輸出：$got"

# 已下架外掛的 tag
got="$(retired_tags "quote schedule git-tools" plugin-quote-v1.0.0 plugin-gzdoom-v1.0.0 plugin-diablo1-v1.0.0 \
  plugin-schedule-v1.2.0 plugin-pixel-aquarium-v1.13.0 plugin-git-tools-v1.6.5 not-a-plugin-tag)"
{ has plugin-gzdoom-v1.0.0 && has plugin-diablo1-v1.0.0 && has plugin-pixel-aquarium-v1.13.0; } \
  && ok "已下架外掛的 tag 被選中" || bad "下架 tag 沒選到"
{ has plugin-quote-v1.0.0 || has plugin-schedule-v1.2.0 || has plugin-git-tools-v1.6.5 || has not-a-plugin-tag; } \
  && bad "活躍外掛或非外掛 tag 被誤選" || ok "活躍外掛與其他 tag 不碰"

# 清單壞掉時 assets 子指令不清理（不呼叫 gh）
echo '{"core":{"version":"1"},"plugins":[]}' > "$T/empty.json"
cmd_assets "$T/empty.json" 2>/dev/null && bad "空清單不該繼續" || ok "空清單直接中止，不刪任何東西"

exit "$FAIL"
