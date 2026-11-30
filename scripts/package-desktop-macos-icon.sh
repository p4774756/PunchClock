#!/usr/bin/env bash
# 把 PNG 編成 .icns。若來源是滿版不透明方圖，會先套上與預設 app-icon 相同的
# macOS Big Sur 格線（1024 畫布、置中 824 squircle、透明邊＋淡陰影）。
# 已留邊的 PNG（例如 app-icon.png 或 dock-icon-b-mac.png）則直接縮放。
# 建議輸出：
#   scripts/generate-macos-app-icon.py --source client/src/main/resources/app-icon.png \
#     --already-templated --icns client/packaging/macos/AppIcon.icns
#   scripts/generate-macos-app-icon.py --source client/src/main/resources/dock-icon-b.png \
#     --template client/src/main/resources/app-icon.png \
#     --icns client/packaging/macos/DockIconB.icns
# jpackage --icon 請指向 client/packaging/macos/AppIcon.icns。
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
PNG="${1:?png path}"
OUT="${2:?icns path}"
TEMPLATE="$ROOT/client/src/main/resources/app-icon.png"
SCRIPT="$ROOT/scripts/generate-macos-app-icon.py"
exec python3 "$SCRIPT" --source "$PNG" --template "$TEMPLATE" --icns "$OUT"
