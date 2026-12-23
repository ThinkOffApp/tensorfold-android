#!/bin/sh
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
  echo "Slack checks need org.json 20240303. Set JSON_JAR to the path of json-20240303.jar." >&2
  exit 1
fi
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -cp "$jar" -d "$tmp" app/src/main/java/com/thinkoff/tensorfold/SlackCore.java tests/SlackCoreTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$tmp:$jar" com.thinkoff.tensorfold.SlackCoreTest
