#!/bin/sh
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
if [ "$#" -lt 1 ] || [ "$#" -gt 4 ]; then
    echo "usage: $0 <adb-serial> [expected-model] [expected-reply] [timeout-seconds]" >&2
    echo "example: $0 192.168.4.40:35577 LFM3-1.7B orange 300" >&2
    exit 2
fi

serial=$1
model=${2-}
expected=${3-orange}
timeout=${4-300}
app_id=com.thinkoff.tensorfold.lab
test_id=$app_id.test
artifact_dir=$ROOT/build/accessibility-e2e/$(printf '%s' "$serial" | tr ':/' '__')
app_apk=$ROOT/app/build/outputs/apk/github/debug/app-github-debug.apk
test_apk=$ROOT/app/build/outputs/apk/androidTest/github/debug/app-github-debug-androidTest.apk
mkdir -p "$artifact_dir"

# ADB can launch the app behind Samsung's lock screen. Detect that before spending time on each test;
# the instrumentation test also checks this to catch a screen relock between preflight and launch.
adb -s "$serial" shell wm dismiss-keyguard >/dev/null 2>&1 || true
adb -s "$serial" shell input keyevent 224 >/dev/null 2>&1 || true
adb -s "$serial" shell cmd statusbar collapse
adb -s "$serial" shell am start -n "$app_id/com.thinkoff.tensorfold.ChatActivity" >/dev/null 2>&1 || true
sleep 2
foreground=$(adb -s "$serial" shell dumpsys activity activities | sed -n 's/.*mFocusedApp=.* u[0-9][0-9]* \([^ /]*\)\/.*/\1/p' | head -1 | tr -d '\r')
lockscreen=$(adb -s "$serial" shell dumpsys window | grep -E 'mShowingLockscreen=true|mDreamingLockscreen=true' | head -1 | tr -d '\r')
if [ "$foreground" != "$app_id" ] || [ -n "$lockscreen" ]; then
    echo "Phone must be unlocked before UI tests; foreground package is ${foreground:-unknown}${lockscreen:+; lock screen is active}. No APK install or display changes were made." >&2
    exit 2
fi

for value in "$model" "$expected" "$timeout"; do
    case "$value" in
        *[!A-Za-z0-9._-]*) echo "model/reply/timeout arguments may contain only letters, digits, dot, underscore, or dash" >&2; exit 2 ;;
    esac
done

case "$timeout" in ''|0|*[!0-9]*) echo "Expected a positive timeout in seconds" >&2; exit 2 ;; esac
. "$ROOT/scripts/uat-display.sh"
sh "$ROOT/scripts/gradlew-linux.sh" assembleGithubDebug assembleGithubDebugAndroidTest --no-daemon --quiet
if ! adb -s "$serial" shell pm path "$app_id" | grep -q '^package:'; then
    echo "Target app $app_id is not installed on $serial; install the APK before running tests." >&2
    exit 2
fi

# Update the already installed app in place, preserving its data; then install only the test APK.
# The Gradle connected-test task uninstalls the target app on this device build.
adb -s "$serial" install -r "$app_apk"
adb -s "$serial" install -r "$test_apk"
set -- am instrument -w -r -e notClass com.thinkoff.tensorfold.CodingProjectTest
if [ -n "$model" ]; then set -- "$@" -e model "$model"; fi
set -- "$@" -e expected "$expected" -e timeoutSeconds "$timeout"
set -- "$@" "$test_id/androidx.test.runner.AndroidJUnitRunner"
set +e
adb -s "$serial" shell "$@" > "$artifact_dir/instrumentation.log" 2>&1
test_status=$?
set -e
# am instrument can exit zero on a crash, a failed assertion or a skipped suite.
if ! awk -v model="$model" '
    /^INSTRUMENTATION_STATUS_CODE: 0$/ { passed++ }
    /^INSTRUMENTATION_STATUS_CODE: -[34]$/ { skipped++ }
    /^INSTRUMENTATION_STATUS_CODE: -[12]$/ { failed++ }
    /^OK \([1-9]/ { ok=1 }
    END {
        printf "Passed %d, skipped %d, failed %d\n", passed, skipped, failed
        if (!ok || !passed || failed || (model != "" && skipped)) exit 1
    }
' "$artifact_dir/instrumentation.log"; then test_status=1; fi
echo "Full instrumentation output: $artifact_dir/instrumentation.log"

# UiAutomator's hierarchy dump comes from Android accessibility nodes, not rendered pixels.
set +e
adb -s "$serial" shell am start -n "$app_id/com.thinkoff.tensorfold.ChatActivity" >/dev/null 2>&1
sleep 2
adb -s "$serial" shell uiautomator dump /sdcard/localfrontier-accessibility.xml >/dev/null 2>&1
dump_status=$?
if [ "$dump_status" -eq 0 ]; then
    adb -s "$serial" exec-out cat /sdcard/localfrontier-accessibility.xml \
        > "$artifact_dir/accessibility-window.xml"
    adb -s "$serial" shell rm -f /sdcard/localfrontier-accessibility.xml
fi
set -e
if [ -s "$artifact_dir/accessibility-window.xml" ]; then
    echo "Accessibility tree: $artifact_dir/accessibility-window.xml"
fi
finish_display
trap - EXIT HUP INT TERM
if [ "$restore_failed" -ne 0 ]; then test_status=1; fi
exit "$test_status"
