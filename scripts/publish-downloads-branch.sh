#!/bin/sh
# Push s26/dist/S26-BetaN.apk to orphan branch downloads-betaN (GitHub raw hosting).
set -eu
ROOT=$(unset CDPATH; cd -- "$(dirname -- "$0")/.." && pwd)
SUFFIX=$(sed -n "s/.*-beta\([0-9]*\).*/\1/p" "$ROOT/app/build.gradle" | head -1)
[ -n "$SUFFIX" ] || { echo "publish-downloads: no beta suffix in build.gradle" >&2; exit 1; }
BR="downloads-beta${SUFFIX}"
APK="$ROOT/s26/dist/S26-Beta${SUFFIX}.apk"
SUM="$ROOT/s26/dist/SHA256SUMS"
[ -f "$APK" ] || { echo "publish-downloads: run scripts/package-s26-beta.sh first" >&2; exit 1; }

work=$(mktemp -d)
trap 'rm -rf "$work"' EXIT
cp "$APK" "$work/S26-Beta${SUFFIX}.apk"
cp "$SUM" "$work/SHA256SUMS"
cd "$work"
git init -q
git checkout -b "$BR"
git add .
git commit -q -m "S26 Beta ${SUFFIX} APK"
echo "publish-downloads: prepared $work — run: git push -f <remote> $BR:$BR"