#!/bin/sh
# The tools' text logic (BridgesCore, AgentTools.parse, both web searches, ConnectTools, ConnectAnswer), Connect from the socket to the answer (ConnectServer), its line (EngineBridge) and the rooms' (RoomTalkCore, RoomAlertCore, RoomReactions, RoomPhotoCore), and a report about an answer (ReportAnswer) on the computer. These tests also run on the phone, RoomPhotoCoreTest not (it makes its pictures with ImageIO).
# Also the picture and sound models, which phones are warned before their download, what asks for a picture or a sound and what does not, the Create menu, and the maker of picture books (in debug builds only).
set -eu
cd "$(dirname "$0")/.."
tmp=$(mktemp -d)
mkdir "$tmp/app" "$tmp/host" "$tmp/models"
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
tests="BridgesCoreTest AgentToolsParseTest WebSearchTest BuiltInSearchCoreTest RoomTalkCoreTest RoomAlertCoreTest RoomReactionsTest RoomPhotoCoreTest ConnectToolsTest ConnectAnswerTest TrialSwitchesTest ReportAnswerTest ImagePromptTest DrawWayTest ImageSafetyTest ChatStoreTest StoryBookTest BookPlaybackTest DocumentStoreTest ImageNativeTest EngineRunsTest AudioPromptTest AudioSafetyTest AudioLoopTest AudioWorkerTest StoryRulesTest StoryPlanTest StoryDraftTest StorySoundTest StoryVoiceTest StoryChatTest StoryMakerTest MusingTest CreateMenuTest"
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
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -cp "$classes:$jar:$android" -d "$tmp/app" \
  -sourcepath app/src/main/java:app/src/debug/java:app/src/nogroup/java:app/src/github/java:app/src/nocontrol/java $files
for t in $tests; do
  "${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$tmp/app:$classes:$jar:$android" "com.thinkoff.tensorfold.$t"
done
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -cp "$tmp/app:$classes:$jar:$android" -d "$tmp/host" \
  $(find tests/host -name '*.java') app/src/main/java/com/thinkoff/tensorfold/ConnectServer.java \
  app/src/main/java/com/thinkoff/tensorfold/ConnectHttp.java tests/ConnectServerTest.java
for t in $host_tests; do
  "${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$tmp/host:$tmp/app:$classes:$jar:$android" "com.thinkoff.tensorfold.$t"
done
# The picture and audio models and their manifests, with the app's own ModelSpec: only EngineSetup is the stand-in, since the real one needs the whole app.
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -cp "$classes:$jar:$android" -d "$tmp/models" \
  -sourcepath app/src/main/java:app/src/nogroup/java:app/src/github/java:app/src/nocontrol/java \
  tests/host/com/thinkoff/tensorfold/EngineSetup.java tests/ImageModelsTest.java tests/AudioModelsTest.java tests/VoiceModelsTest.java tests/StoryDownloadsTest.java tests/MediaSupportTest.java tests/WhatsNewTextTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$tmp/models:$classes:$jar:$android" com.thinkoff.tensorfold.ImageModelsTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$tmp/models:$classes:$jar:$android" com.thinkoff.tensorfold.AudioModelsTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$tmp/models:$classes:$jar:$android" com.thinkoff.tensorfold.VoiceModelsTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$tmp/models:$classes:$jar:$android" com.thinkoff.tensorfold.StoryDownloadsTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$tmp/models:$classes:$jar:$android" com.thinkoff.tensorfold.MediaSupportTest
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$tmp/models:$classes:$jar:$android" com.thinkoff.tensorfold.WhatsNewTextTest

# Run the image worker against a deterministic fake without shadowing the real JNI class in other tests.
mkdir "$tmp/picture"
"${JAVA_HOME:+$JAVA_HOME/bin/}javac" -encoding UTF-8 -cp "$tmp/app:$classes:$jar:$android" -d "$tmp/picture" \
  tests/host-image/com/thinkoff/tensorfold/ImageNative.java app/src/main/java/com/thinkoff/tensorfold/ImageJob.java \
  app/src/main/java/com/thinkoff/tensorfold/ImageRequest.java tests/ImageJobTest.java
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -cp "$tmp/picture:$tmp/app:$classes:$jar:$android" com.thinkoff.tensorfold.ImageJobTest
