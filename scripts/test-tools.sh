#!/bin/sh
# The tools' text logic (BridgesCore, AgentTools.parse, ConnectTools, ConnectAnswer), the rooms' (RoomTalkCore) and what
# a tester's engine.env may switch (TrialSwitches) on the computer.
set -eu
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT HUP INT TERM
jar=${1:-${JSON_JAR:-}}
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
tests="BridgesCoreTest AgentToolsParseTest RoomTalkCoreTest ConnectToolsTest ConnectAnswerTest TrialSwitchesTest"
files=
for t in $tests; do files="$files tests/$t.java"; done
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -cp "$jar:$android" -d "$tmp" \
  -sourcepath app/src/main/java:app/src/nogroup/java:app/src/github/java:app/src/nocontrol/java $files
for t in $tests; do
  "${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$tmp:$jar:$android" "com.thinkoff.tensorfold.$t"
done
