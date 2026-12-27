#!/bin/sh
# Run on a configured phone. The debug APK must already be installed with NewTermux set up.
set -eu
if [ "$#" -lt 1 ] || [ "$#" -gt 2 ]; then
    echo "Usage: $0 ADB_SERIAL [rounds|continuous]" >&2
    exit 2
fi
serial=$1
rounds=${2:-1}
case "$rounds" in
    continuous) ;;
    *[!0-9]*|0|'') echo "Expected a positive round count or continuous" >&2; exit 2 ;;
esac
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
cd "$ROOT"
app=com.thinkoff.tensorfold.lab
if ! adb -s "$serial" shell pm path "$app" | grep -q '^package:'; then
    echo "Select the configured lab app device." >&2
    exit 2
fi
artifact_dir="$ROOT/build/project-e2e/$(date +%Y%m%d-%H%M%S)-$$"
mkdir -p "$artifact_dir"
echo "Logs in $artifact_dir"
. "$ROOT/scripts/uat-display.sh"
python3 tests/test_coding_project.py
sh scripts/gradlew-linux.sh :app:testGithubDebugUnitTest :app:assembleGithubDebug :app:assembleGithubDebugAndroidTest
adb -s "$serial" install -r app/build/outputs/apk/github/debug/app-github-debug.apk
adb -s "$serial" install -r app/build/outputs/apk/androidTest/github/debug/app-github-debug-androidTest.apk

i=1
while [ "$rounds" = continuous ] || [ "$i" -le "$rounds" ]; do
    if [ -e "$artifact_dir/stop" ]; then break; fi
    if ! kill -0 "$guard_pid" 2>/dev/null; then echo "Display guard ended" >&2; exit 1; fi
    log="$artifact_dir/round-$i.log"
    echo "Project round $i of $rounds"
    printf '%s\t%s\t' "$i" "$(date -u +%FT%TZ)" >> "$artifact_dir/timings.tsv"
    adb -s "$serial" shell am instrument -w -r -e project true -e composer true \
        -e class com.thinkoff.tensorfold.CodingProjectTest \
        "$app.test/androidx.test.runner.AndroidJUnitRunner" > "$log" 2>&1
    if ! grep -q '^OK (1 test)' "$log"; then
        tail -30 "$log" >&2
        exit 1
    fi
    grep '^Time:' "$log" | tee -a "$artifact_dir/timings.tsv"
    i=$((i+1))
done
finish_display
trap - EXIT
exit "$restore_failed"
