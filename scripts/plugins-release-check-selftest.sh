#!/usr/bin/env bash
# #1642 plugins-release-check.sh 單元測試（純 bash，需要 jq、curl、sha256sum，用 file:// 不需要網路）。
set -uo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
# shellcheck source=plugins-release-check.sh
source "$DIR/plugins-release-check.sh"

T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
FAIL=0
ok()  { echo "ok   - $1"; }
bad() { echo "FAIL - $1" >&2; FAIL=1; }
B="https://example.test/releases/download/plugins/"

mkdir -p "$T/out" "$T/rel"
printf 'old-build' > "$T/rel/syshelper-plugin-timer-1.1.0.jar"
printf 'new-build-different-timestamp' > "$T/out/syshelper-plugin-timer-1.1.0.jar"
printf 'git-1.4.0' > "$T/out/syshelper-plugin-git-tools-1.4.0.jar"
printf 'unused' > "$T/out/syshelper-plugin-quote-1.0.0.jar"
OLD_SHA="$(_sha256 "$T/rel/syshelper-plugin-timer-1.1.0.jar")"
GIT_SHA="$(_sha256 "$T/out/syshelper-plugin-git-tools-1.4.0.jar")"

# 1. keep 模式：同名但 sha256 不同的 jar 不上傳；清單採用的新 jar 上傳；清單沒用到的不上傳
cat > "$T/dry.json" <<EOT
{"core":{"version":"4.5.0"},"plugins":[
 {"id":"timer","version":"1.1.0","url":"${B}syshelper-plugin-timer-1.1.0.jar","sha256":"$OLD_SHA","size":9},
 {"id":"git-tools","version":"1.4.0","url":"${B}syshelper-plugin-git-tools-1.4.0.jar","sha256":"$GIT_SHA","size":9},
 {"id":"quote","version":"1.1.0","url":"${B}syshelper-plugin-quote-1.1.0.jar","sha256":"aa","size":1}
]}
EOT
sel="$(select_uploads "$T/dry.json" "$B" "$T"/out/*.jar 2>"$T/sel.err")"
grep -q 'timer-1.1.0.jar' <<<"$sel" && bad "同名不同 sha256 的 timer 被選進上傳" || ok "同名不同 sha256 的 jar 不上傳"
grep -q 'git-tools-1.4.0.jar' <<<"$sel" && ok "清單採用的新 jar 會上傳" || bad "git-tools 沒被選上"
grep -q 'quote-1.0.0.jar' <<<"$sel" && bad "清單沒用到的 quote 被選上" || ok "清單沒用到的 jar 不上傳"
grep -q '略過 syshelper-plugin-timer-1.1.0.jar' "$T/sel.err" && ok "略過時有說明" || bad "略過沒有說明"

# 2. sha256 大小寫不影響
jq --arg s "${GIT_SHA^^}" '.plugins[1].sha256 = $s' "$T/dry.json" > "$T/dry2.json"
select_uploads "$T/dry2.json" "$B" "$T/out/syshelper-plugin-git-tools-1.4.0.jar" 2>/dev/null | grep -q git-tools \
  && ok "sha256 大寫也比對得到" || bad "sha256 大寫比對失敗"

# 3. verify：全部相符通過
FB="file://$T/rel/"
cp "$T/out/syshelper-plugin-git-tools-1.4.0.jar" "$T/rel/"
mk() { # $1 timer sha  $2 timer size
cat <<EOT
{"core":{"version":"4.5.0"},"plugins":[
 {"id":"timer","version":"1.1.0","url":"${FB}syshelper-plugin-timer-1.1.0.jar","sha256":"$1","size":$2},
 {"id":"git-tools","version":"1.4.0","url":"${FB}syshelper-plugin-git-tools-1.4.0.jar","sha256":"$GIT_SHA","size":9},
 {"id":"pdf","version":"1.0.0","url":"https://example.invalid/other/syshelper-plugin-pdf-1.0.0.jar","sha256":"bb","size":1}
]}
EOT
}
mk "$OLD_SHA" 9 > "$T/good.json"
verify_manifest "$T/good.json" "$FB" >/dev/null 2>&1 && ok "verify：全部相符通過" || bad "verify：相符卻失敗"

# 4. verify：sha256 不符要失敗（就是 #1642 的 502 情境）
NEW_SHA="$(_sha256 "$T/out/syshelper-plugin-timer-1.1.0.jar")"
mk "$NEW_SHA" 9 > "$T/badsha.json"
verify_manifest "$T/badsha.json" "$FB" >/dev/null 2>"$T/v.err" && bad "verify：sha256 不符沒擋下" || ok "verify：sha256 不符會失敗"
grep -q 'sha256 不符' "$T/v.err" && ok "verify：錯誤訊息寫 sha256 不符" || bad "verify：缺 sha256 錯誤訊息"

# 5. verify：size 不符要失敗
mk "$OLD_SHA" 10 > "$T/badsize.json"
verify_manifest "$T/badsize.json" "$FB" >/dev/null 2>"$T/v2.err" && bad "verify：size 不符沒擋下" || ok "verify：size 不符會失敗"
grep -q 'size 不符' "$T/v2.err" && ok "verify：錯誤訊息寫 size 不符" || bad "verify：缺 size 錯誤訊息"

# 6. verify：檔案不存在要失敗
rm "$T/rel/syshelper-plugin-timer-1.1.0.jar"
verify_manifest "$T/good.json" "$FB" >/dev/null 2>&1 && bad "verify：缺檔沒擋下" || ok "verify：缺檔會失敗"

# 7. verify：前綴外的項目略過；前綴內一個都沒有要失敗
verify_manifest "$T/good.json" "file://$T/none/" >/dev/null 2>&1 && bad "verify：沒有驗到任何外掛卻通過" || ok "verify：沒有驗到任何外掛會失敗"

# 8. verify：缺 sha256 欄位要失敗
cp "$T/out/syshelper-plugin-timer-1.1.0.jar" "$T/rel/"
jq '.plugins[0] |= del(.sha256)' "$T/good.json" > "$T/nosha.json"
verify_manifest "$T/nosha.json" "$FB" >/dev/null 2>&1 && bad "verify：缺 sha256 欄位沒擋下" || ok "verify：缺 sha256 欄位會失敗"

# 9. 指令列介面
bash "$DIR/plugins-release-check.sh" select "$T/dry.json" "$B" "$T"/out/*.jar 2>/dev/null | grep -q git-tools \
  && ok "CLI select 可用" || bad "CLI select 失敗"
bash "$DIR/plugins-release-check.sh" bogus >/dev/null 2>&1; [[ $? -eq 2 ]] && ok "CLI 未知指令回 2" || bad "CLI 未知指令沒回 2"

[[ "$FAIL" -eq 0 ]] && echo "全部通過" || { echo "有測試失敗" >&2; exit 1; }
