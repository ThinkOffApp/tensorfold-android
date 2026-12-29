#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
tmp=$(mktemp -d)
trap 'rm -r "$tmp"' EXIT
sed '/^import android\./d; s/android\.os\.SystemClock/SystemClock/' app/src/main/java/com/thinkoff/tensorfold/Ear.java > "$tmp/Ear.java"
javac -encoding UTF-8 -d "$tmp" "$tmp/Ear.java" app/src/main/java/com/thinkoff/tensorfold/Loudness.java tests/ear/EarTest.java
java -cp "$tmp" com.thinkoff.tensorfold.EarTest
