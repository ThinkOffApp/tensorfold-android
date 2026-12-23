#!/bin/sh
set -eu
cd "$(dirname "$0")/../.."
tmp=$(mktemp -d)
trap 'rm -r "$tmp"' EXIT
base=app/src/main/java/com/thinkoff/tensorfold
sed '/^import android\./d' "$base/SpeechLoop.java" > "$tmp/SpeechLoop.java"
javac -encoding UTF-8 -d "$tmp" "$tmp/SpeechLoop.java" "$base/SpeechText.java" tests/chat-mic/ChatMicTest.java
java -cp "$tmp" com.thinkoff.tensorfold.ChatMicTest
