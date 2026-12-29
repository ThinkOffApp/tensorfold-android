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
  app/src/main/java/com/thinkoff/tensorfold/DownloadRuns.java tests/DownloadRunsTest.java \
  app/src/main/java/com/thinkoff/tensorfold/StartCrash.java tests/StartCrashTest.java \
  app/src/main/java/com/thinkoff/tensorfold/GpuCheckStart.java tests/GpuCheckStartTest.java \
  app/src/main/java/com/thinkoff/tensorfold/ConnectHttp.java tests/ConnectHttpTest.java \
  app/src/main/java/com/thinkoff/tensorfold/SignInWait.java tests/SignInWaitTest.java \
  app/src/main/java/com/thinkoff/tensorfold/SpeechText.java tests/SpeechTextTest.java \
  app/src/main/java/com/thinkoff/tensorfold/RoomReadout.java tests/RoomReadoutTest.java \
  app/src/main/java/com/thinkoff/tensorfold/RoomQwenCore.java tests/RoomQwenCoreTest.java \
  app/src/main/java/com/thinkoff/tensorfold/VoiceLanguage.java tests/VoiceLanguageTest.java \
  app/src/main/java/com/thinkoff/tensorfold/Musing.java tests/MusingTest.java \
  app/src/main/java/com/thinkoff/tensorfold/ModelStorage.java tests/ModelStorageTest.java \
  app/src/main/java/com/thinkoff/tensorfold/FleetCore.java tests/FleetCoreTest.java \
  app/src/main/java/com/thinkoff/tensorfold/Thoughts.java tests/ThoughtsTest.java \
  app/src/main/java/com/thinkoff/tensorfold/CallCore.java tests/CallCoreTest.java \
  app/src/main/java/com/thinkoff/tensorfold/MessageCore.java tests/MessageCoreTest.java \
  app/src/main/java/com/thinkoff/tensorfold/RichText.java tests/RichTextTest.java \
  app/src/main/java/com/thinkoff/tensorfold/RoomText.java tests/RoomTextTest.java \
  app/src/main/java/com/thinkoff/tensorfold/ChatScroll.java tests/ChatScrollTest.java \
  app/src/main/java/com/thinkoff/tensorfold/HardwareCore.java tests/HardwareCoreTest.java \
  app/src/main/java/com/thinkoff/tensorfold/PendantHIDCore.java tests/PendantHIDCoreTest.java \
  app/src/main/java/com/thinkoff/tensorfold/PendantCameraCore.java tests/PendantCameraCoreTest.java \
  app/src/main/java/com/thinkoff/tensorfold/Starters.java tests/StartersTest.java \
  app/src/main/java/com/thinkoff/tensorfold/CanvasCore.java tests/CanvasCoreTest.java \
  app/src/main/java/com/thinkoff/tensorfold/FriendlyStats.java tests/FriendlyStatsTest.java \
  app/src/main/java/com/thinkoff/tensorfold/PersonalStart.java tests/PersonalStartTest.java \
  app/src/main/java/com/thinkoff/tensorfold/TextPacer.java tests/TextPacerTest.java \
  app/src/main/java/com/thinkoff/tensorfold/LostLink.java tests/LostLinkTest.java \
  app/src/main/java/com/thinkoff/tensorfold/EngineBridge.java app/src/main/java/com/thinkoff/tensorfold/EngineRuns.java tests/EngineRunsTest.java \
  app/src/main/java/com/thinkoff/tensorfold/SystemText.java tests/SystemTextTest.java \
  app/src/main/java/com/thinkoff/tensorfold/Sketch.java app/src/main/java/com/thinkoff/tensorfold/StoryPath.java tests/SketchTest.java app/src/main/java/com/thinkoff/tensorfold/PremiumText.java tests/PremiumTextTest.java app/src/main/java/com/thinkoff/tensorfold/BridgesCore.java app/src/main/java/com/thinkoff/tensorfold/SlackCore.java app/src/main/java/com/thinkoff/tensorfold/BridgeDay.java tests/BridgeDayTest.java app/src/main/java/com/thinkoff/tensorfold/GmailCore.java tests/GmailCoreTest.java app/src/main/java/com/thinkoff/tensorfold/OutlookCore.java tests/OutlookCoreTest.java app/src/main/java/com/thinkoff/tensorfold/FingerDraw.java \
  app/src/main/java/com/thinkoff/tensorfold/CalendarCore.java app/src/main/java/com/thinkoff/tensorfold/DriveCore.java \
  app/src/main/java/com/thinkoff/tensorfold/GoogleText.java tests/CalendarCoreTest.java tests/DriveCoreTest.java \
  app/src/phonecontrol/java/com/thinkoff/tensorfold/ScreenNode.java app/src/phonecontrol/java/com/thinkoff/tensorfold/ScreenDump.java \
  app/src/phonecontrol/java/com/thinkoff/tensorfold/SensitiveAction.java app/src/phonecontrol/java/com/thinkoff/tensorfold/VisionGroundingCore.java app/src/phonecontrol/java/com/thinkoff/tensorfold/PhonePlan.java \
  app/src/phonecontrol/java/com/thinkoff/tensorfold/PhoneLoop.java tests/PhoneControlTest.java tests/VisionGroundingTest.java \
  app/src/phonecontrol/java/com/thinkoff/tensorfold/DirectCommand.java app/src/phonecontrol/java/com/thinkoff/tensorfold/QuickAction.java tests/DirectCommandTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.GpuCheckStartTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.SpeechTextTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.RoomReadoutTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.RoomQwenCoreTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.VoiceLanguageTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.MusingTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.ModelStorageTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.FleetCoreTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.ThoughtsTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.CallCoreTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.MessageCoreTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.RichTextTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.RoomTextTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.ChatScrollTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.HardwareCoreTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.PendantHIDCoreTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.PendantCameraCoreTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.StartersTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.CanvasCoreTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.FriendlyStatsTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.PersonalStartTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.PhoneControlTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.VisionGroundingTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.DirectCommandTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.TextPacerTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.LostLinkTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.EngineRunsTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.SystemTextTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.SketchTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.PremiumTextTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.BridgeDayTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.GmailCoreTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.CalendarCoreTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.DriveCoreTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.OutlookCoreTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.DownloadPolicyTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.DownloadRunsTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.StartCrashTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.ConnectHttpTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.SignInWaitTest
sh scripts/test-slack.sh
sh scripts/test-tools.sh

"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$voice_test_dir" com.thinkoff.tensorfold.ConnectionEpochTest
