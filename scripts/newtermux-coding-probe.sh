#!/bin/sh
# githubDebug NewTermux MCP probe. adb is setup/inspection only.
#   sh scripts/newtermux-coding-probe.sh
#   sh scripts/newtermux-coding-probe.sh --coding
set -eu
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

probe=cache/newtermux-probe.json
"$ADB" -s "$SERIAL" shell -T run-as "$PKG" rm -f "$probe"
set -- -n "$PKG/com.thinkoff.tensorfold.ChatActivity" -a com.thinkoff.tensorfold.NEWTERMUX_PROBE
if [ "$CODING" = 1 ]; then set -- "$@" --ez coding true; fi
"$ADB" -s "$SERIAL" shell am start "$@" >/dev/null

i=0
json=
# The probe runs asynchronously. exec-out can return a remote cat error as
# successful stdout. Use shell v2 and wait for the complete JSON object.
while [ "$i" -lt 180 ]; do
  if result=$("$ADB" -s "$SERIAL" shell -T run-as "$PKG" cat "$probe" 2>/dev/null); then
    case "$result" in
      '{'*'}') json=$result; break ;;
    esac
  fi
  i=$((i + 2))
  sleep 2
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
