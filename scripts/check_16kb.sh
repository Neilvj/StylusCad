#!/usr/bin/env bash
# Checks that every native library in an APK supports 16 KB pages.
# Usage: scripts/check_16kb.sh app/build/outputs/apk/debug/app-debug.apk
source "$(dirname "${BASH_SOURCE[0]}")/common.sh"
find_ndk

APK="${1:-$ROOT/app/build/outputs/apk/debug/app-debug.apk}"
[ -f "$APK" ] || die "APK not found: $APK (build the app first)."

READELF="$(ls "$NDK"/toolchains/llvm/prebuilt/*/bin/llvm-readelf* 2>/dev/null | head -n 1)"
[ -n "$READELF" ] || die "llvm-readelf not found in the NDK."

TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
unzip -q -o "$APK" 'lib/arm64-v8a/*.so' -d "$TMP"

bad=0
for so in "$TMP"/lib/arm64-v8a/*.so; do
  # Every LOAD segment must be aligned to at least 16 KB (0x4000).
  min=0
  for a in $("$READELF" -lW "$so" | awk '$1=="LOAD"{print $NF}'); do
    if [ "$min" -eq 0 ] || [ $((a)) -lt "$min" ]; then min=$((a)); fi
  done
  if [ "$min" -ge 16384 ]; then
    echo "OK    $(basename "$so")  ($((min / 1024)) KB)"
  else
    echo "FAIL  $(basename "$so")  ($((min / 1024)) KB)"; bad=1
  fi
done

# The libraries must also sit on 16 KB boundaries inside the APK itself.
ZIPALIGN="$(ls "$SDK"/build-tools/*/zipalign* 2>/dev/null | sort -V | tail -n 1 || true)"
if [ -n "$ZIPALIGN" ]; then
  if "$ZIPALIGN" -c -P 16 4 "$APK" >/dev/null; then echo "OK    APK zip alignment"; else echo "FAIL  APK zip alignment"; bad=1; fi
fi

exit $bad
