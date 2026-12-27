#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
voice_test_dir=$(mktemp -d)
trap 'rm -rf "$voice_test_dir"' EXIT HUP INT TERM
# android.jar only to compile: BridgesCore names org.json, which these tests never reach.
ANDROID_JAR="${ANDROID_JAR:-$(ls -d "${ANDROID_HOME:-$HOME/Library/Android/sdk}"/platforms/android-*/android.jar | sort -V | tail -1)}"
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -cp "$ANDROID_JAR" -d "$voice_test_dir" \
  app/src/main/java/com/thinkoff/tensorfold/ConnectionEpoch.java tests/ConnectionEpochTest.java \
  app/src/main/java/com/thinkoff/tensorfold/DownloadPolicy.java tests/DownloadPolicyTest.java \
  app/src/main/java/com/thinkoff/tensorfold/ChatContext.java app/src/main/java/com/thinkoff/tensorfold/ConnectTools.java tests/ConnectToolsTest.java \
  app/src/main/java/com/thinkoff/tensorfold/ConnectHttp.java tests/ConnectHttpTest.java \
  app/src/main/java/com/thinkoff/tensorfold/SpeechText.java tests/SpeechTextTest.java \
  app/src/main/java/com/thinkoff/tensorfold/Musing.java tests/MusingTest.java \
  app/src/main/java/com/thinkoff/tensorfold/Thoughts.java tests/ThoughtsTest.java \
  app/src/main/java/com/thinkoff/tensorfold/RichText.java tests/RichTextTest.java \
  app/src/main/java/com/thinkoff/tensorfold/ChatScroll.java tests/ChatScrollTest.java \
  app/src/main/java/com/thinkoff/tensorfold/Starters.java tests/StartersTest.java \
  app/src/main/java/com/thinkoff/tensorfold/CanvasCore.java tests/CanvasCoreTest.java \
  app/src/main/java/com/thinkoff/tensorfold/FriendlyStats.java tests/FriendlyStatsTest.java \
  app/src/main/java/com/thinkoff/tensorfold/PersonalStart.java tests/PersonalStartTest.java \
  app/src/main/java/com/thinkoff/tensorfold/TextPacer.java tests/TextPacerTest.java \
  app/src/main/java/com/thinkoff/tensorfold/LostLink.java tests/LostLinkTest.java \
  app/src/main/java/com/thinkoff/tensorfold/SystemText.java tests/SystemTextTest.java \
  app/src/main/java/com/thinkoff/tensorfold/Sketch.java app/src/main/java/com/thinkoff/tensorfold/StoryPath.java tests/SketchTest.java app/src/main/java/com/thinkoff/tensorfold/FingerDraw.java \
  app/src/phonecontrol/java/com/thinkoff/tensorfold/ScreenNode.java app/src/phonecontrol/java/com/thinkoff/tensorfold/ScreenDump.java app/src/phonecontrol/java/com/thinkoff/tensorfold/SensitiveAction.java app/src/phonecontrol/java/com/thinkoff/tensorfold/VisionGroundingCore.java \
  app/src/phonecontrol/java/com/thinkoff/tensorfold/PhonePlan.java app/src/phonecontrol/java/com/thinkoff/tensorfold/PhoneLoop.java app/src/phonecontrol/java/com/thinkoff/tensorfold/DirectCommand.java app/src/phonecontrol/java/com/thinkoff/tensorfold/QuickAction.java \
  tests/PhoneControlTest.java tests/VisionGroundingTest.java tests/DirectCommandTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.SpeechTextTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.MusingTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.ThoughtsTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.RichTextTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.ChatScrollTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.StartersTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.CanvasCoreTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.FriendlyStatsTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.PersonalStartTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.PhoneControlTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.VisionGroundingTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.DirectCommandTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.TextPacerTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.LostLinkTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.SystemTextTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.SketchTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.DownloadPolicyTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.ConnectHttpTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir:app/libs/json.jar" com.thinkoff.tensorfold.ConnectToolsTest
sh scripts/test-slack.sh

"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.ConnectionEpochTest
