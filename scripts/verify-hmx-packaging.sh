#!/bin/sh
# SM8850 lab builds need libhmx_prefill_skel.so in the APK (FastRPC CDSP).
set -eu
ROOT=$(unset CDPATH; cd -- "$(dirname -- "$0")/.." && pwd)
SKEL="$ROOT/app/src/main/jniLibs/arm64-v8a/libhmx_prefill_skel.so"
APK="${1:-$ROOT/app/build/outputs/apk/github/debug/app-github-debug.apk}"
[ -f "$SKEL" ] || { echo "verify-hmx: missing $SKEL" >&2; exit 1; }
if [ -f "$APK" ]; then
  unzip -l "$APK" | grep -q 'lib/arm64-v8a/libhmx_prefill_skel.so' || {
    echo "verify-hmx: $APK does not contain libhmx_prefill_skel.so" >&2
    exit 1
  }
fi
echo "verify-hmx: OK"