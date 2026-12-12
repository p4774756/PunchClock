#!/usr/bin/env bash
# #1745 plugins Release 舊 jar 與已下架外掛 tag 的清理。需要 jq；實際刪除需要 gh（assets）或 git（tags）。
#
# 保留策略（assets）：
#   - plugins.json 目前引用的 jar 一律保留（絕不刪）。
#   - jar 檔名裡的外掛名稱跟清單裡某個外掛 id 相同（活躍外掛）：只保留最新 N 版（預設 3），其餘刪除。
#   - jar 檔名的外掛名稱不在清單裡（已退役或舊命名，例如 timer）：只保留清單引用的檔案，其餘全部刪除。
#   - 非 syshelper-plugin-<名稱>-<主.次.修>.jar 的檔案（例如 plugins.json）一律不碰。
#
# 用法：
#   scripts/plugins-release-prune.sh assets [--keep N] [--dry-run] [--base <url 前綴>] <plugins.json 路徑或網址>
#       讀 plugins Release 目前的附件（gh release view plugins），依上面規則刪除多餘 jar。
#   scripts/plugins-release-prune.sh tags [--dry-run] [--remote origin]
#       刪除遠端上「外掛 id 已不在 plugins/*/pom.xml」的 plugin-<id>-v<版號> tag（已下架外掛）。
#
# 也可以 source 進來直接呼叫 prune_candidates／retired_tags（自測用）。
set -uo pipefail

DEFAULT_BASE="https://github.com/p4774756/PunchClock/releases/download/plugins/"

# prune_candidates <manifest.json> <keep> <base-url> <附件名稱...>：印出（一行一個）該刪除的附件名稱
prune_candidates() {
  local manifest="$1" keep="$2" base="$3"; shift 3
  local -A referenced=() active=()
  local u id name
  while IFS= read -r u; do
    [[ "$u" == "$base"* ]] && referenced["${u#"$base"}"]=1
  done < <(jq -r '.plugins[].url // empty' "$manifest")
  while IFS= read -r id; do
    [[ -n "$id" ]] && active["$id"]=1
  done < <(jq -r '.plugins[].id // empty' "$manifest")

  local -A versions=()   # 名稱 → 該名稱所有版號（空白分隔）
  local re='^syshelper-plugin-(.+)-([0-9]+\.[0-9]+\.[0-9]+)\.jar$'
  for name in "$@"; do
    if [[ "$name" =~ $re ]]; then
      versions["${BASH_REMATCH[1]}"]+="${BASH_REMATCH[2]} "
    fi
  done

  local group ver
  for group in "${!versions[@]}"; do
    if [[ -n "${active[$group]:-}" ]]; then
      local -A keepset=()
      while IFS= read -r ver; do keepset["$ver"]=1; done \
        < <(tr ' ' '\n' <<<"${versions[$group]}" | sed '/^$/d' | sort -t. -k1,1nr -k2,2nr -k3,3nr | head -n "$keep")
      for ver in ${versions[$group]}; do
        name="syshelper-plugin-${group}-${ver}.jar"
        if [[ -z "${keepset[$ver]:-}" && -z "${referenced[$name]:-}" ]]; then printf '%s\n' "$name"; fi
      done
      unset keepset
    else
      for ver in ${versions[$group]}; do
        name="syshelper-plugin-${group}-${ver}.jar"
        if [[ -z "${referenced[$name]:-}" ]]; then printf '%s\n' "$name"; fi
      done
    fi
  done | sort
}

# retired_tags <已知外掛 id（空白分隔）> <tag...>：印出 id 不在已知清單的 plugin-<id>-v<版號> tag
retired_tags() {
  local ids=" $1 " tag; shift
  local re='^plugin-(.+)-v[0-9]+\.[0-9]+\.[0-9]+$'
  for tag in "$@"; do
    if [[ "$tag" =~ $re ]] && [[ "$ids" != *" ${BASH_REMATCH[1]} "* ]]; then
      printf '%s\n' "$tag"
    fi
  done
}

cmd_assets() {
  local keep=3 dry=0 base="$DEFAULT_BASE" src=""
  while [[ $# -gt 0 ]]; do
    case "$1" in
      --keep) keep="$2"; shift 2 ;;
      --dry-run) dry=1; shift ;;
      --base) base="$2"; shift 2 ;;
      *) src="$1"; shift ;;
    esac
  done
  [[ -n "$src" ]] || { echo "用法：$0 assets [--keep N] [--dry-run] [--base URL] <plugins.json>" >&2; return 2; }
  [[ "$keep" =~ ^[1-9][0-9]*$ ]] || { echo "--keep 要是正整數：$keep" >&2; return 2; }
  local tmp manifest
  tmp="$(mktemp -d)"; manifest="$tmp/plugins.json"
  if [[ -f "$src" ]]; then cp "$src" "$manifest"
  elif ! curl -fsSL --retry 3 "$src" -o "$manifest"; then echo "下載不到清單：$src" >&2; rm -rf "$tmp"; return 1; fi
  # 清單壞掉或空的時候什麼都不刪，免得把全部 jar 當成沒被引用
  if ! jq -e '.core.version and (.plugins | type == "array" and length > 0)' "$manifest" >/dev/null; then
    echo "清單格式不對或沒有外掛，不清理：$src" >&2; rm -rf "$tmp"; return 1
  fi
  local names
  if ! names="$(gh release view plugins --json assets -q '.assets[].name')"; then
    echo "讀不到 plugins Release 附件" >&2; rm -rf "$tmp"; return 1
  fi
  local -a assets del
  mapfile -t assets <<<"$names"
  mapfile -t del < <(prune_candidates "$manifest" "$keep" "$base" "${assets[@]}")
  rm -rf "$tmp"
  if [[ ${#del[@]} -eq 0 || -z "${del[0]}" ]]; then echo "沒有需要清理的 jar"; return 0; fi
  local n fail=0
  for n in "${del[@]}"; do
    if [[ $dry -eq 1 ]]; then echo "[dry-run] 會刪除 $n"
    elif gh release delete-asset plugins "$n" -y; then echo "已刪除 $n"
    else echo "刪除失敗 $n" >&2; fail=1; fi
  done
  return "$fail"
}

cmd_tags() {
  local dry=0 remote=origin
  while [[ $# -gt 0 ]]; do
    case "$1" in
      --dry-run) dry=1; shift ;;
      --remote) remote="$2"; shift 2 ;;
      *) echo "未知參數：$1" >&2; return 2 ;;
    esac
  done
  local root ids tags
  root="$(git rev-parse --show-toplevel)" || return 1
  ids="$(grep -h '<syshelper.plugin.id>' "$root"/plugins/*/pom.xml | sed -E 's#.*<syshelper.plugin.id>([^<]+)</.*#\1#' | tr '\n' ' ')"
  [[ -n "${ids// /}" ]] || { echo "找不到任何外掛 id，不清理 tag" >&2; return 1; }
  tags="$(git ls-remote --tags "$remote" 'plugin-*' | awk '{print $2}' | sed 's#^refs/tags/##' | grep -v '\^{}$' || true)"
  local -a old
  mapfile -t old < <(retired_tags "$ids" $tags)
  if [[ ${#old[@]} -eq 0 || -z "${old[0]}" ]]; then echo "沒有已下架外掛的 tag"; return 0; fi
  local t fail=0
  for t in "${old[@]}"; do
    if [[ $dry -eq 1 ]]; then echo "[dry-run] 會刪除遠端 tag $t"
    elif git push "$remote" --delete "refs/tags/$t" >/dev/null 2>&1; then echo "已刪除遠端 tag $t"
    else echo "刪除失敗 $t" >&2; fail=1; fi
  done
  return "$fail"
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  sub="${1:-}"; shift || true
  case "$sub" in
    assets) cmd_assets "$@" ;;
    tags) cmd_tags "$@" ;;
    *) echo "用法：$0 assets|tags …" >&2; exit 2 ;;
  esac
fi
