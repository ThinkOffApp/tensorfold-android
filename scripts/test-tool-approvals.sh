#!/bin/sh
# Run after installing matching githubDebug and githubDebugAndroidTest APKs.
set -eu
serial=${1:?Usage: test-tool-approvals.sh ADB_SERIAL}
root=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
dir=$(mktemp -d "$root/build/approval-XXXXXX")
echo "Approval logs in $dir"
ui=com.thinkoff.tensorfold.ChatAccessibilityTest
runner=com.thinkoff.tensorfold.lab.test/androidx.test.runner.AndroidJUnitRunner
adb -s "$serial" shell input keyevent 224
for method in pendingApprovalStaysVisibleWithFollowPaused adbRecoveryCommandRemainsReadable commandRuleWarningIsCancelableAndDoesNotSaveAGrant; do
    echo "Running $method"
    log=$dir/$method.log
    adb -s "$serial" shell am instrument -w -r -e class "$ui#$method" "$runner" >"$log" 2>&1 || {
        cat "$log"
        exit 1
    }
    if ! grep -q '^OK (1 test)' "$log" || ! grep -q '^INSTRUMENTATION_STATUS_CODE: 0' "$log"; then
        cat "$log"
        exit 1
    fi
    grep '^Time:' "$log"
done
