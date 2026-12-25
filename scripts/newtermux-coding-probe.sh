#!/bin/sh
# githubDebug NewTermux MCP probe. adb is setup/inspection only.
#   sh scripts/newtermux-coding-probe.sh
#   sh scripts/newtermux-coding-probe.sh --coding
set -eu
ROOT=$(unset CDPATH; cd -- "$(dirname -- "$0")/.." && pwd)
PKG="${ANDROID_PACKAGE:-com.thinkoff.tensorfold.lab}"
ADB="${ADB_PATH:-/usr/local/bin/adb}"
SERIAL="${ADBMCP_ALLOWED_DEVICES:-}"
CODING=0
if [ "${1:-}" = "--coding" ]; then CODING=1; fi

die() { echo "newtermux-probe: FAIL — $*" >&2; exit 1; }
ok() { echo "newtermux-probe: OK — $*"; }

if [ -z "$SERIAL" ]; then
  SERIAL=$("$ADB" devices | awk 'NR>1 && $2=="device" {print $1; exit}')
fi
[ -n "$SERIAL" ] || die "no device"

"$ADB" -s "$SERIAL" shell "run-as $PKG rm -f cache/newtermux-probe.json" >/dev/null 2>&1 || true
if [ "$CODING" = 1 ]; then
  "$ADB" -s "$SERIAL" shell am start -a com.thinkoff.tensorfold.NEWTERMUX_PROBE --ez coding true \
    -n "$PKG/com.thinkoff.tensorfold.ChatActivity" >/dev/null
else
  "$ADB" -s "$SERIAL" shell am start -a com.thinkoff.tensorfold.NEWTERMUX_PROBE \
    -n "$PKG/com.thinkoff.tensorfold.ChatActivity" >/dev/null
fi

i=0
json=
while [ "$i" -lt 90 ]; do
  json=$("$ADB" -s "$SERIAL" exec-out run-as "$PKG" cat cache/newtermux-probe.json 2>/dev/null) && [ -n "$json" ] && break
  i=$((i + 1))
  sleep 1
done
[ -n "$json" ] || die "no cache/newtermux-probe.json"
printf '%s\n' "$json"
printf '%s' "$json" | grep -q '"ok": true' || die "probe ok=false"
printf '%s' "$json" | grep -q '"execute"' || die "execute missing"
if [ "$CODING" = 1 ]; then
  printf '%s' "$json" | grep -q 'newtermux-python-ok' || die "python check missing"
  printf '%s' "$json" | grep -q 'newtermux-clang-ok' || die "clang check missing"
  ok "python and clang"
else
  ok "execute listed"
fi
