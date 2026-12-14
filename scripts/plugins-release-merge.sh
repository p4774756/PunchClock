#!/usr/bin/env bash
# #1543 更新固定的 plugins Release（外掛獨立發版）。給 GitHub Actions 用，需要 GH_TOKEN 與 gh、java。
#
# 用法：
#   scripts/plugins-release-merge.sh <tool.jar> <core.json> <base-url> <strict|keep> [plugin.jar...]
#
#   tool.jar   含 PluginsManifestTool 的主程式 jar（SysHelper-core.jar）
#   core.json  提供 core 區段的清單（最新主程式 Release 的 plugins.json）
#   base-url   這些外掛 jar 的下載位址前綴（固定 Release 或主程式 Release）
#   strict     外掛發版：版號比清單舊、或版號相同但內容不同就失敗
#   keep       主程式發版順手同步：遇到上述情況保留清單原本的項目
#
# 會：確保 plugins Release 存在（不標 latest）→ 下載目前清單 → 合併 → 上傳 plugins.json
#     → 依清單改寫 Release 說明（每個外掛各自一段最新說明） → 確認 latest 仍是主程式 Release。外掛 jar 由呼叫端自行先上傳。
set -euo pipefail

TOOL="${1:?tool.jar}"
CORE_JSON="${2:?core.json}"
BASE_URL="${3:?base-url}"
MODE="${4:?strict|keep}"
shift 4

TAG="${PLUGINS_RELEASE_TAG:-plugins}"
WORK="$(mktemp -d)"
REPO_ARGS=()
if [[ -n "${GITHUB_REPOSITORY:-}" ]]; then
  REPO_ARGS=(--repo "$GITHUB_REPOSITORY")
fi

latest_core_tag() {
  gh release view "${REPO_ARGS[@]}" --json tagName -q .tagName 2>/dev/null || true
}

LATEST_BEFORE="$(latest_core_tag)"

if ! gh release view "$TAG" "${REPO_ARGS[@]}" >/dev/null 2>&1; then
  echo "建立固定 Release ${TAG}（不標 latest）"
  gh release create "$TAG" "${REPO_ARGS[@]}" --title "SysHelper 外掛" --latest=false \
    --notes "SysHelper 外掛清單與外掛 jar。外掛獨立發版用，App 會讀這裡的 plugins.json。"
fi

BASE_JSON="$WORK/base.json"
if ! gh release download "$TAG" "${REPO_ARGS[@]}" -p plugins.json -O "$BASE_JSON" >/dev/null 2>&1; then
  echo "固定 Release 還沒有 plugins.json，從空清單開始"
  BASE_JSON="-"
fi

# #1602 每個外掛各自的最新說明：把 plugin-<id>-v<版號> tag 訊息整理成 <id>@<版號>.md，
# 合併時寫進 plugins.json 對應項目的 notes 欄位（只動這次留下來的版本；其他項目保留自己原本的 notes）。
NOTES_DIR="$WORK/notes"
mkdir -p "$NOTES_DIR"
git fetch --tags --force --quiet origin >/dev/null 2>&1 || true
bash "$(dirname "${BASH_SOURCE[0]}")/plugins-release-notes-from-tags.sh" "$NOTES_DIR"

# 已下架外掛（scripts/plugins-retired.txt）：合併時從清單移除，不會被後來的發版加回來。
RETIRED_FILE="$(dirname "${BASH_SOURCE[0]}")/plugins-retired.txt"

OUT="$WORK/plugins.json"
java -Dsyshelper.notes.dir="$NOTES_DIR" -Dsyshelper.retired.file="$RETIRED_FILE" -cp "$TOOL" com.example.plugin.PluginsManifestTool merge "$OUT" "$BASE_JSON" \
  "$CORE_JSON" "$BASE_URL" "$MODE" "$@" >/dev/null
jq -e '.core.version and (.plugins | type == "array")' "$OUT" >/dev/null
cat "$OUT"

gh release upload "$TAG" "${REPO_ARGS[@]}" "$OUT" --clobber

# 說明文字完全由 plugins.json 產生（#1602）：每個外掛各自一段最新說明，加上目前版本。
# 主程式發版只換 core 區段與較新的外掛，其他外掛的 notes 原樣保留（延續 #1579）。
NOTES="$WORK/notes.md"
bash "$(dirname "${BASH_SOURCE[0]}")/plugins-release-notes.sh" "$OUT" > "$NOTES"
gh release edit "$TAG" "${REPO_ARGS[@]}" --notes-file "$NOTES" >/dev/null

# 固定 Release 絕不能變成 latest（App 與網站靠 latest 找主程式）。
LATEST_AFTER="$(latest_core_tag)"
if [[ "$LATEST_AFTER" == "$TAG" ]]; then
  echo "警告：${TAG} 被標成 latest，改回 ${LATEST_BEFORE}" >&2
  if [[ -n "$LATEST_BEFORE" && "$LATEST_BEFORE" != "$TAG" ]]; then
    gh release edit "$LATEST_BEFORE" "${REPO_ARGS[@]}" --latest >/dev/null
  fi
  exit 1
fi
echo "完成：${TAG}/plugins.json 已更新（latest 仍是 ${LATEST_AFTER}）"
