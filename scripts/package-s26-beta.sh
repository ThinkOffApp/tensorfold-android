#!/bin/sh
# Build githubDebug, copy to s26/dist/S26-BetaN.apk, write SHA256SUMS.
set -eu
ROOT=$(unset CDPATH; cd -- "$(dirname -- "$0")/.." && pwd)
VER=$(sed -n "s/.*versionName '\([^']*\)'.*/\1/p" "$ROOT/app/build.gradle" | head -1)
SUFFIX=$(printf '%s' "$VER" | sed -n 's/.*-beta\([0-9]*\).*/\1/p')
if [ -z "$SUFFIX" ]; then
  echo "package-s26-beta: could not parse beta number from $VER" >&2
  exit 1
fi

echo "package-s26-beta: version $VER (Beta $SUFFIX)"
sh "$ROOT/scripts/gradlew-linux.sh" testGithubDebugUnitTest assembleGithubDebug
OUT="$ROOT/app/build/outputs/apk/github/debug/app-github-debug.apk"
[ -f "$OUT" ] || { echo "package-s26-beta: missing $OUT" >&2; exit 1; }
( cd "$ROOT" && mkdir -p s26/dist )
NAME="S26-Beta${SUFFIX}.apk"
cp "$OUT" "$ROOT/s26/dist/$NAME"
(
  cd "$ROOT/s26/dist"
  sha256sum "$NAME" > SHA256SUMS
)
echo "package-s26-beta: wrote s26/dist/$NAME"
cat "$ROOT/s26/dist/SHA256SUMS"