#!/usr/bin/env bash
# 在 macOS 上編譯 client/src/main/resources/native/libpunchclock.dylib
# （universal arm64 + x86_64）。最低系統版本預設 11.0，與 2026-11-23 預編
# 二進位（f47624fc）的 minos 相同；可用 MACOSX_DEPLOYMENT_TARGET 覆寫。
#
# 需要：clang、macOS SDK、含 include/jni.h 的 JDK（JAVA_HOME）。
#
# 用法（在 repo 根目錄，或任何目錄都會自己找到根）：
#   JAVA_HOME="$HOME/.local/jdk/Contents/Home" scripts/build-mac-native.sh
set -euo pipefail

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$ROOT/client/src/main/native/mac/MacFrames.m"
OUT="${1:-$ROOT/client/src/main/resources/native/libpunchclock.dylib}"
MINOS="${MACOSX_DEPLOYMENT_TARGET:-11.0}"

if [ "$(uname -s)" != "Darwin" ]; then
  echo "這個腳本只能在 macOS 上編譯 libpunchclock.dylib。" >&2
  exit 1
fi

if [ ! -f "$SRC" ]; then
  echo "找不到原生碼：$SRC" >&2
  exit 1
fi

if [ -z "${JAVA_HOME:-}" ]; then
  if [ -x "$HOME/.local/jdk/Contents/Home/bin/java" ]; then
    JAVA_HOME="$HOME/.local/jdk/Contents/Home"
  elif command -v /usr/libexec/java_home >/dev/null 2>&1 && /usr/libexec/java_home >/dev/null 2>&1; then
    JAVA_HOME="$(/usr/libexec/java_home)"
  fi
fi

if [ -z "${JAVA_HOME:-}" ] || [ ! -f "$JAVA_HOME/include/jni.h" ]; then
  echo "請設定 JAVA_HOME 為含 include/jni.h 的 JDK（例如 Temurin）。" >&2
  exit 1
fi

if [ ! -f "$JAVA_HOME/include/darwin/jni_md.h" ]; then
  echo "這個 JDK 沒有 darwin JNI 標頭：$JAVA_HOME/include/darwin/jni_md.h" >&2
  exit 1
fi

SDKROOT="${SDKROOT:-$(xcrun --sdk macosx --show-sdk-path)}"
mkdir -p "$(dirname "$OUT")"

clang -dynamiclib -fobjc-arc -fPIC \
  -mmacosx-version-min="$MINOS" \
  -arch arm64 -arch x86_64 \
  -isysroot "$SDKROOT" \
  -I"$JAVA_HOME/include" \
  -I"$JAVA_HOME/include/darwin" \
  -framework Cocoa \
  -install_name libpunchclock.dylib \
  -o "$OUT" \
  "$SRC"

echo "已寫入 $OUT"
lipo -info "$OUT"
echo "minos（兩架構應皆為 $MINOS）："
for arch in x86_64 arm64; do
  printf '  %s: ' "$arch"
  otool -arch "$arch" -l "$OUT" | awk '
    /LC_BUILD_VERSION/ || /LC_VERSION_MIN_MACOSX/ {p=1}
    p && /minos/ {print; exit}
    p && /version/ && !/sdk/ && !/cmd/ {print; exit}
  '
done
echo "JNI 符號："
nm -gU -arch arm64 "$OUT"
