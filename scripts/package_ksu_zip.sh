#!/usr/bin/env bash
set -euo pipefail

# Packages ksu_module/ into a flashable KernelSU zip (auto-fetches arm64 frida-inject if absent)
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
MOD_SRC="$ROOT/ksu_module"
STAGE="/tmp/z60u_ksu_stage"
FRIDA_VER="${FRIDA_VER:-17.9.1}"

rm -rf "$STAGE"
mkdir -p "$STAGE/bin"
cp -R "$MOD_SRC/"* "$STAGE/"

if [[ ! -f "$STAGE/bin/frida-inject" ]]; then
  echo "Downloading frida-inject-${FRIDA_VER}-android-arm64..."
  curl -L -o "/tmp/frida-inject.xz" \
    "https://github.com/frida/frida/releases/download/${FRIDA_VER}/frida-inject-${FRIDA_VER}-android-arm64.xz"
  xz -dc "/tmp/frida-inject.xz" > "$STAGE/bin/frida-inject"
  rm -f "/tmp/frida-inject.xz"
fi

chmod 755 "$STAGE/bin/frida-inject" "$STAGE/"*.sh

OUT_ZIP="$ROOT/z60u-full-aod-ksu-v1.7.0.zip"
rm -f "$OUT_ZIP"
(
  cd "$STAGE"
  zip -q -r "$OUT_ZIP" .
)
rm -rf "$STAGE"
echo "Packaged KernelSU module -> $OUT_ZIP ($(du -h "$OUT_ZIP" | cut -f1))"
