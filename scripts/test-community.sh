#!/bin/sh
# The community (public rooms on our own server) on the computer, against a pretend server in this process. Nothing
# here reaches the internet. "scripts/test-community.sh serve 8787" keeps that server running for the emulator.
set -eu
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT HUP INT TERM
jar=${JSON_JAR:-}
if [ -z "$jar" ]; then
  cache=${GRADLE_USER_HOME:-"$HOME/.gradle"}/caches/modules-2/files-2.1/org.json/json/20240303
  for candidate in "$cache"/*/json-20240303.jar "$HOME/.m2/repository/org/json/json/20240303/json-20240303.jar"; do
    if [ -f "$candidate" ]; then jar=$candidate; break; fi
  done
fi
if [ ! -f "$jar" ]; then
  echo "Community checks need org.json 20240303. Set JSON_JAR to the path of json-20240303.jar." >&2
  exit 1
fi
android=${ANDROID_JAR:-$(ls -d "${ANDROID_HOME:-$HOME/Library/Android/sdk}"/platforms/android-*/android.jar | sort -V | tail -1)}
bin=${JAVA_HOME:+$JAVA_HOME/bin/}
# Use compiled Android dependencies without replacing the host test doubles or inlining the APK community URL.
classes=${TF_DEBUG_CLASSES:-app/build/intermediates/javac/githubDebug/compileGithubDebugJavaWithJavac/classes}
src=app/src/main/java/com/thinkoff/tensorfold
# The build makes R; here every name the code uses is enough.
mkdir -p "$tmp/gen/com/thinkoff/tensorfold" "$tmp/out"
{
  echo "package com.thinkoff.tensorfold; final class R {"
  for type in $(grep -rhoE '\bR\.[a-z]+\.[a-z_0-9]+' app/src/main/java app/src/nogroup/java app/src/github/java app/src/nocontrol/java | cut -d. -f2 | sort -u); do
    echo "static final class $type { static final int"
    grep -rhoE "\bR\.$type\.[a-z_0-9]+" app/src/main/java app/src/nogroup/java app/src/github/java app/src/nocontrol/java | cut -d. -f3 | sort -u | sed 's/$/ = 1,/'
    echo "end = 0; }"
  done
  echo "}"
} > "$tmp/gen/com/thinkoff/tensorfold/R.java"
"${bin}javac" -encoding UTF-8 -nowarn -proc:none -cp "$jar:$android:$classes" -d "$tmp/out" \
  -sourcepath tests/host-community:"$tmp/gen":app/src/main/java:app/src/nogroup/java:app/src/github/java:app/src/nocontrol/java \
  tests/host-community/com/thinkoff/tensorfold/*.java "$src/Community.java" "$src/RoomsScreen.java" "$src/RoomAttach.java" \
  tests/host-community/android/util/LruCache.java tests/PretendCommunity.java tests/HostedCoreTest.java tests/HostedReaderTest.java \
  tests/HostedApiTest.java tests/HostedStepsTest.java tests/TwoServersTest.java
# The computer's Java has no PATCH; the tests set it, which Java allows only with this.
open=--add-opens=java.base/java.net=ALL-UNNAMED
if [ "${1:-}" = serve ]; then
  "${bin}java" $open -cp "$tmp/out:$jar:$android:$classes" com.thinkoff.tensorfold.PretendCommunity "${2:-8787}"
  exit
fi
for t in HostedCoreTest HostedReaderTest HostedApiTest HostedStepsTest TwoServersTest; do
  "${bin}java" $open -cp "$tmp/out:$jar:$android:$classes" com.thinkoff.tensorfold.$t
done
