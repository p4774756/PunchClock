#!/usr/bin/env bash
# #1602 把 plugin-<id>-v<版號> annotated tag 的訊息（繁中條列）整理成 <輸出資料夾>/<id>@<版號>.md，
# 給 PluginsManifestTool merge（-Dsyshelper.notes.dir）寫進 plugins.json 對應外掛、對應版號的 notes 欄位。
# 這同時是舊格式的自動轉換：舊清單沒有 notes，只要該版有 tag，下一次合併就會補上。
#
# 用法：scripts/plugins-release-notes-from-tags.sh <輸出資料夾> [git 目錄，預設目前資料夾]
# 只處理 annotated tag（輕量 tag 的「訊息」是 commit 訊息，不是發版說明）。
set -euo pipefail
OUT="${1:?輸出資料夾}"
REPO="${2:-.}"
mkdir -p "$OUT"
count=0
while IFS= read -r tag; do
  if [[ ! "$tag" =~ ^plugin-([a-z0-9][a-z0-9._-]*)-v([0-9]+\.[0-9]+\.[0-9]+)$ ]]; then
    continue
  fi
  id="${BASH_REMATCH[1]}"; ver="${BASH_REMATCH[2]}"
  type="$(git -C "$REPO" for-each-ref --format='%(objecttype)' "refs/tags/$tag")"
  [[ "$type" == "tag" ]] || continue
  msg="$(git -C "$REPO" for-each-ref --format='%(contents)' "refs/tags/$tag")"
  # 去掉 tag 訊息尾端可能附的 PGP 簽章區塊
  msg="$(printf '%s\n' "$msg" | sed '/^-----BEGIN PGP SIGNATURE-----$/,$d')"
  [[ -n "${msg//[[:space:]]/}" ]] || continue
  printf '%s\n' "$msg" > "$OUT/${id}@${ver}.md"
  count=$((count + 1))
done < <(git -C "$REPO" tag -l 'plugin-*')
echo "整理了 ${count} 個外掛 tag 說明到 $OUT" >&2
