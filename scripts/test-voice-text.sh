#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
voice_test_dir=$(mktemp -d)
trap 'rm -rf "$voice_test_dir"' EXIT HUP INT TERM
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -d "$voice_test_dir" \
  app/src/main/java/com/thinkoff/tensorfold/ConnectionEpoch.java tests/ConnectionEpochTest.java \
  app/src/main/java/com/thinkoff/tensorfold/DownloadPolicy.java tests/DownloadPolicyTest.java \
  app/src/main/java/com/thinkoff/tensorfold/ConnectHttp.java tests/ConnectHttpTest.java \
  app/src/main/java/com/thinkoff/tensorfold/SpeechText.java tests/SpeechTextTest.java \
  app/src/main/java/com/thinkoff/tensorfold/Musing.java tests/MusingTest.java \
  app/src/main/java/com/thinkoff/tensorfold/RichText.java tests/RichTextTest.java \
  app/src/main/java/com/thinkoff/tensorfold/Starters.java tests/StartersTest.java \
  app/src/main/java/com/thinkoff/tensorfold/CanvasCore.java tests/CanvasCoreTest.java \
  app/src/main/java/com/thinkoff/tensorfold/FriendlyStats.java tests/FriendlyStatsTest.java \
  app/src/main/java/com/thinkoff/tensorfold/PersonalStart.java tests/PersonalStartTest.java \
  app/src/main/java/com/thinkoff/tensorfold/TextPacer.java tests/TextPacerTest.java \
  app/src/main/java/com/thinkoff/tensorfold/LostLink.java tests/LostLinkTest.java \
  app/src/main/java/com/thinkoff/tensorfold/SystemText.java tests/SystemTextTest.java \
  app/src/main/java/com/thinkoff/tensorfold/Sketch.java app/src/main/java/com/thinkoff/tensorfold/StoryPath.java tests/SketchTest.java app/src/main/java/com/thinkoff/tensorfold/FingerDraw.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.SpeechTextTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.MusingTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.RichTextTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.StartersTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.CanvasCoreTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.FriendlyStatsTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.PersonalStartTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.TextPacerTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.LostLinkTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.SystemTextTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.SketchTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.DownloadPolicyTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.ConnectHttpTest
sh scripts/test-slack.sh

"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.ConnectionEpochTest
