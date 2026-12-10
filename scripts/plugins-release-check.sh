#!/usr/bin/env bash
# #1642 外掛發版的兩道防呆（release-plugin.yml、package-desktop.yml 用）。需要 jq、curl、sha256sum。
#
# 用法：
#   scripts/plugins-release-check.sh select <dry.json> <base-url> <jar...>
#     印出（一行一個）真的要上傳的本機 jar：清單裡要同時有 url == <base-url><檔名> 且 sha256 == 本機 jar 的 sha256。
#     keep 模式保留舊條目時，同名但內容不同（例如重新打包時間戳不同）的 jar 不會被選上，
#     所以絕不會用 --clobber 蓋掉已發佈、清單仍記著舊 sha256 的同名 jar。
#   scripts/plugins-release-check.sh verify <plugins.json 路徑或網址> [只驗這個網址前綴]
#     逐一下載清單裡的外掛 jar，實際核對 sha256 與 size 和清單完全一致；任一不符就失敗（exit 1）。
#     沒給前綴時全部驗證。
#
# 也可以 source 進來直接呼叫 select_uploads／verify_manifest（自測用）。
set -uo pipefail

_sha256() { sha256sum "$1" | awk '{print $1}'; }
_size() { wc -c < "$1" | tr -d '[:space:]'; }

# select_uploads <dry.json> <base-url> <jar...>
select_uploads() {
  local dry="$1" base="$2"; shift 2
  local jar name sha
  for jar in "$@"; do
    [[ -f "$jar" ]] || continue
    name="$(basename "$jar")"
    sha="$(_sha256 "$jar")"
    if jq -e --arg u "${base}${name}" --arg s "$sha" \
        'any(.plugins[]; .url == $u and ((.sha256 // "") | ascii_downcase) == $s)' "$dry" >/dev/null; then
      printf '%s\n' "$jar"
    elif jq -e --arg u "${base}${name}" 'any(.plugins[]; .url == $u)' "$dry" >/dev/null; then
      echo "略過 ${name}：清單保留同名舊檔（sha256 不同），不覆蓋已發佈的 jar" >&2
    fi
  done
}

# verify_manifest <plugins.json 路徑或網址> [網址前綴]
verify_manifest() {
  local src="$1" prefix="${2:-}"
  local tmp manifest fail=0 checked=0
  tmp="$(mktemp -d)"
  manifest="$tmp/plugins.json"
  if [[ -f "$src" ]]; then
    cp "$src" "$manifest"
  elif ! curl -fsSL --retry 3 "$src" -o "$manifest"; then
    echo "下載不到清單：$src" >&2; rm -rf "$tmp"; return 1
  fi
  if ! jq -e '.core.version and (.plugins | type == "array" and length > 0)' "$manifest" >/dev/null; then
    echo "清單格式不對：$src" >&2; rm -rf "$tmp"; return 1
  fi
  local id ver url want_sha want_size got_sha got_size
  while IFS=$'\t' read -r id ver url want_sha want_size; do
    if [[ -n "$prefix" && "$url" != "$prefix"* ]]; then
      echo "skip $id $ver（不在 $prefix）"
      continue
    fi
    checked=$((checked + 1))
    if [[ -z "$want_sha" || -z "$want_size" ]]; then
      echo "FAIL $id $ver：清單缺 sha256 或 size" >&2; fail=1; continue
    fi
    if ! curl -fsSL --retry 3 "$url" -o "$tmp/jar"; then
      echo "FAIL $id $ver：下載不到 $url" >&2; fail=1; continue
    fi
    got_sha="$(_sha256 "$tmp/jar")"
    got_size="$(_size "$tmp/jar")"
    if [[ "$got_sha" != "${want_sha,,}" ]]; then
      echo "FAIL $id $ver：sha256 不符（清單 $want_sha，實際 $got_sha）$url" >&2; fail=1
    elif [[ "$got_size" != "$want_size" ]]; then
      echo "FAIL $id $ver：size 不符（清單 $want_size，實際 $got_size）$url" >&2; fail=1
    else
      echo "ok   $id $ver sha256=$got_sha size=$got_size"
    fi
    rm -f "$tmp/jar"
  done < <(jq -r '.plugins[] | [.id, .version, .url, (.sha256 // ""), ((.size // "") | tostring)] | @tsv' "$manifest")
  rm -rf "$tmp"
  if [[ "$checked" -eq 0 ]]; then
    echo "沒有任何外掛被驗證（前綴 $prefix）" >&2; return 1
  fi
  return "$fail"
}

if [[ "${BASH_SOURCE[0]}" == "$0" ]]; then
  cmd="${1:-}"; shift || true
  case "$cmd" in
    select) [[ $# -ge 2 ]] || { echo "用法：$0 select <dry.json> <base-url> <jar...>" >&2; exit 2; }; select_uploads "$@" ;;
    verify) [[ $# -ge 1 ]] || { echo "用法：$0 verify <plugins.json> [prefix]" >&2; exit 2; }; verify_manifest "$@" ;;
    *) echo "用法：$0 select|verify …" >&2; exit 2 ;;
  esac
fi
