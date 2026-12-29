#!/bin/sh
# The tools' text logic (BridgesCore, AgentTools.parse, both web searches, ConnectTools, ConnectAnswer), Connect from the socket to the answer (ConnectServer), its line (EngineBridge) and the rooms' (RoomTalkCore, RoomReactions) on the computer. These tests also run on the phone.
set -eu
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
mkdir "$tmp/app" "$tmp/host"
trap 'rm -rf "$tmp"' EXIT HUP INT TERM
jar=${1:-${JSON_JAR:-app/libs/json.jar}}
if [ -z "$jar" ]; then
  cache=${GRADLE_USER_HOME:-"$HOME/.gradle"}/caches/modules-2/files-2.1/org.json/json/20240303
  for candidate in "$cache"/*/json-20240303.jar "$HOME/.m2/repository/org/json/json/20240303/json-20240303.jar"; do
    if [ -f "$candidate" ]; then jar=$candidate; break; fi
  done
fi
if [ ! -f "$jar" ]; then
  echo "Tool checks need org.json 20240303. Set JSON_JAR to the path of json-20240303.jar." >&2
  exit 1
fi
android=${ANDROID_JAR:-$(ls -d "${ANDROID_HOME:-$HOME/Library/Android/sdk}"/platforms/android-*/android.jar | sort -V | tail -1)}
tests="BridgesCoreTest AgentToolsParseTest WebSearchTest BuiltInSearchCoreTest RoomTalkCoreTest RoomReactionsTest ConnectToolsTest ConnectAnswerTest TrialSwitchesTest WhatsNewTextTest"
# These run with tests/host in front: a few of Android's and the app's own classes that need no phone.
host_tests="EngineRunsTest EngineBridgeQueueTest ConnectServerTest"
# Use the same bridge, Callo and storage classes the debug APK uses.
classes=${TF_DEBUG_CLASSES:-app/build/intermediates/javac/githubDebug/compileGithubDebugJavaWithJavac/classes}
if [ ! -f "$classes/com/thinkoff/tensorfold/EngineBridge.class" ]; then
  echo "Run the Gradle task compileGithubDebugJavaWithJavac before the host checks." >&2
  exit 1
fi
files=
for t in $tests EngineBridgeQueueTest EngineRunsTest; do files="$files tests/$t.java"; done
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -cp "$classes:$jar:$android" -d "$tmp/app" $files
for t in $tests; do
  "${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$tmp/app:$classes:$jar:$android" "com.thinkoff.tensorfold.$t"
done
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -cp "$tmp/app:$classes:$jar:$android" -d "$tmp/host" \
  $(find tests/host -name '*.java') app/src/main/java/com/thinkoff/tensorfold/ConnectServer.java \
  app/src/main/java/com/thinkoff/tensorfold/ConnectHttp.java tests/ConnectServerTest.java
for t in $host_tests; do
  "${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$tmp/host:$tmp/app:$classes:$jar:$android" "com.thinkoff.tensorfold.$t"
done
