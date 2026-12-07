#!/usr/bin/env bash
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
# #1492 安裝版內建完整版 SysHelper.jar（含外掛種子，第一次開就有全部工具）；
# 之後 App 內更新只換使用者資料夾的主程式 jar，不用重新下載安裝檔。
JAR="$ROOT/client/target/SysHelper.jar"
RUNTIME_IMAGE="$ROOT/build/desktop-runtime"
DESKTOP_BUILD="$ROOT/build/desktop"
APP_NAME="SysHelper"
MAIN_CLASS="com.example.SklbabyLauncher"
ICON="${1:?icon file (.icns or .ico)}"
# macOS 請用 client/packaging/macos/AppIcon.icns（已依 Big Sur 格線留邊）。
PACKAGE_TYPE="${2:?dmg|exe}"
VERSION="${3:-4.0.0}"
DMG_NAME="${4:-SysHelper-mac.dmg}"
# jpackage 只接受數字版號。tag v4.0.0-r2 這類重跑標記去掉後綴。
VERSION="${VERSION%%-*}"

trim_playwright_driver() {
  local target="$1"
  local pkg="$2"
  # Windows runner 的 Git Bash 不一定有 zip。用 Python 重寫 jar：
  # 只留目標平台的 driver JavaScript，拿掉 node 執行檔（單顆約 30–40MB）。
  local py="python3"
  if ! command -v python3 >/dev/null 2>&1; then
    py="python"
  fi
  "$py" - "$target" "$pkg" "$(uname -m)" << 'PY'
import os
import sys
import zipfile

target, pkg, arch = sys.argv[1], sys.argv[2], sys.argv[3]
if pkg == "exe":
    keep = "win32_x64"
elif arch == "arm64":
    keep = "mac-arm64"
else:
    keep = "mac"
node_names = {"node", "node.exe"}
tmp = target + ".trim"
with zipfile.ZipFile(target, "r") as src, zipfile.ZipFile(tmp, "w") as dst:
    for info in src.infolist():
        parts = info.filename.split("/")
        if len(parts) >= 2 and parts[0] == "driver":
            if parts[1] != keep or parts[-1] in node_names:
                continue
        out = zipfile.ZipInfo(filename=info.filename, date_time=info.date_time)
        out.compress_type = info.compress_type
        out.external_attr = info.external_attr
        dst.writestr(out, src.read(info.filename))
os.replace(tmp, target)
PY
}

if [[ ! -f "$JAR" ]]; then
  echo "Missing $JAR — run mvn package first" >&2
  exit 1
fi

mkdir -p "$DESKTOP_BUILD"
rm -rf "$RUNTIME_IMAGE"

PACK_JAR="$DESKTOP_BUILD/SysHelper-pack.jar"
cp "$JAR" "$PACK_JAR"
trim_playwright_driver "$PACK_JAR" "$PACKAGE_TYPE"

# #769 之後 Playwright driver 改第一次使用時下載，shade jar 已排除 driver/**。
# 若舊包仍含 driver，只禁止把 node 執行檔打進去；不再要求 package.json 一定在 jar 裡。
if jar tf "$PACK_JAR" | grep -E 'driver/.*/node(\.exe)?$' >/dev/null; then
  echo "Playwright node binary is still inside the pack jar" >&2
  exit 1
fi

# #1492 外掛 jar 在執行時才載入，jdeps 看不到；一起掃，免得安裝版的 Java 少了外掛要用的模組。
SCAN_JARS=("$PACK_JAR")
for plugin_jar in "$ROOT"/plugins/*/target/syshelper-plugin-*.jar; do
  [[ -f "$plugin_jar" ]] || continue
  case "$(basename "$plugin_jar")" in original-*) continue ;; esac
  SCAN_JARS+=("$plugin_jar")
done
MODULES="$(jdeps --print-module-deps --ignore-missing-deps --multi-release 11 -q "${SCAN_JARS[@]}")"
# jlink 最少要含 desktop／http；jdeps 若漏掉則補上。
# jdk.localedata：中文星期等在地格式；jdk.charsets：Windows 中文系統的 MS950 等編碼；
# jdk.unsupported：Gson 等函式庫；jdk.zipfs：讀 jar／zip。
EXTRA_MODULES=(java.desktop java.net.http java.sql java.naming java.management jdk.crypto.ec
  jdk.localedata jdk.charsets jdk.unsupported jdk.zipfs)
if [[ "$PACKAGE_TYPE" == "exe" ]]; then
  # Windows 憑證存放區（公司 SSL 攔截憑證）
  EXTRA_MODULES+=(jdk.crypto.mscapi)
fi
for extra in "${EXTRA_MODULES[@]}"; do
  if [[ ",$MODULES," != *",$extra,"* ]]; then
    MODULES="${MODULES:+$MODULES,}$extra"
  fi
done

jlink \
  --add-modules "$MODULES" \
  --strip-debug \
  --no-man-pages \
  --no-header-files \
  --compress=zip-9 \
  --include-locales=en,zh \
  --output "$RUNTIME_IMAGE"

INPUT_DIR="$DESKTOP_BUILD/input"
rm -rf "$INPUT_DIR"
mkdir -p "$INPUT_DIR"
# 安裝目錄內的 jar 名沿用 SKLbaby.jar（ClientUpdateInstaller.APP_JAR_NAME 以此找內建版，使用者看不到）。
cp "$PACK_JAR" "$INPUT_DIR/SKLbaby.jar"

# Windows jpackage 對非 ASCII --name 會失敗；名稱保持 ASCII。
JPACKAGE_NAME="$APP_NAME"

JPACKAGE_ARGS=(
  --name "$JPACKAGE_NAME"
  --app-version "$VERSION"
  --vendor "SysHelper"
  --input "$INPUT_DIR"
  --main-jar SKLbaby.jar
  --main-class "$MAIN_CLASS"
  --runtime-image "$RUNTIME_IMAGE"
  --icon "$ICON"
  --java-options "-Dfile.encoding=UTF-8"
  --java-options "-Djava.awt.headless=false"
)

OUT_FILE=""
if [[ "$PACKAGE_TYPE" == "dmg" ]]; then
  STAGE="$DESKTOP_BUILD/dmg-root"
  rm -rf "$STAGE"
  mkdir -p "$STAGE"
  jpackage "${JPACKAGE_ARGS[@]}" --type app-image --dest "$STAGE"
  APP_BUNDLE="$STAGE/$APP_NAME.app"
  PLIST="$APP_BUNDLE/Contents/Info.plist"
  if [[ -f "$PLIST" ]]; then
    # JDK 21 支援 macOS 11+；避免 jpackage 設過高的最低版本導致 macOS 12 無法開啟。
    if /usr/libexec/PlistBuddy -c "Set :LSMinimumSystemVersion 11.0" "$PLIST" 2>/dev/null; then
      :
    else
      /usr/libexec/PlistBuddy -c "Add :LSMinimumSystemVersion string 11.0" "$PLIST"
    fi
  fi
  OUT_FILE="$DESKTOP_BUILD/$DMG_NAME"
  rm -f "$OUT_FILE"
  # UDZO 對已壓縮的 jar 幫助不大；UDBZ 能再壓 runtime 裡的 libjvm。
  hdiutil create -quiet -volname "$APP_NAME" -srcfolder "$STAGE" -ov -format UDBZ "$OUT_FILE"
elif [[ "$PACKAGE_TYPE" == "exe" ]]; then
  rm -f "$DESKTOP_BUILD"/*.exe
  JPACKAGE_ARGS+=(--description "SysHelper desktop utility")
  # #1492 只裝給目前使用者（不需要管理員權限）、可選安裝位置、建立開始功能表捷徑。
  # 固定 upgrade UUID，新版安裝檔會直接覆蓋舊版。
  jpackage "${JPACKAGE_ARGS[@]}" --type exe \
    --win-per-user-install \
    --win-dir-chooser \
    --win-menu \
    --win-menu-group "SysHelper" \
    --win-upgrade-uuid "8f7c2d4e-4b1a-4c55-9e0e-1492a5e1c0de" \
    --dest "$DESKTOP_BUILD"
  produced="$DESKTOP_BUILD/${JPACKAGE_NAME}-${VERSION}.exe"
  # Windows 上腳本與檔名編碼可能對不上中文，改抓這次唯一的 exe。
  if [[ ! -f "$produced" ]]; then
    produced="$(find "$DESKTOP_BUILD" -maxdepth 1 -type f -name '*.exe' -print | head -n 1)"
  fi
  if [[ -z "${produced}" || ! -f "$produced" ]]; then
    echo "jpackage did not produce an exe in $DESKTOP_BUILD" >&2
    ls -la "$DESKTOP_BUILD" >&2 || true
    exit 1
  fi
  OUT_FILE="$DESKTOP_BUILD/${WIN_EXE_NAME:-SysHelper-win.exe}"
  mv -f "$produced" "$OUT_FILE"
else
  echo "Unsupported package type: $PACKAGE_TYPE" >&2
  exit 1
fi

if [[ ! -f "$OUT_FILE" ]]; then
  echo "jpackage did not produce an installer" >&2
  exit 1
fi

bytes="$(wc -c < "$OUT_FILE" | tr -d ' ')"
echo "Built $OUT_FILE ($bytes bytes)"
max_bytes=$((90 * 1024 * 1024))
min_bytes=$((15 * 1024 * 1024))
if (( bytes > max_bytes || bytes < min_bytes )); then
  echo "Installer size $bytes is outside 15–90 MiB" >&2
  exit 1
fi
