#!/bin/sh
# #1361 產生 Release 附的 plugins.json（id、version、url、sha256、size）。
# 先跑過 mvn -pl client-dist -am package。
# 用法：scripts/build-plugins-manifest.sh v4.5.0 [out.json]
set -eu
TAG="${1:?usage: build-plugins-manifest.sh <tag> [out.json]}"
OUT="${2:-client/target/plugins.json}"
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
CORE=client/target/SysHelper-core.jar
[ -f "$CORE" ] || { echo "missing $CORE" >&2; exit 1; }
# 只收正式外掛 jar（排除 shade 留下的 original-*.jar）
PLUGINS=$(ls plugins/*/target/syshelper-plugin-*.jar | grep -v '/original-' | sort)
[ -n "$PLUGINS" ] || { echo "no plugin jars" >&2; exit 1; }
# shellcheck disable=SC2086
java -cp "$CORE" com.example.plugin.PluginsManifestTool "$OUT" \
  "https://github.com/p4774756/PunchClock/releases/download/${TAG}/" "$CORE" $PLUGINS >/dev/null
echo "$OUT"
