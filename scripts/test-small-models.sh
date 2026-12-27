#!/bin/sh
set -eu
ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
if [ "$#" -lt 2 ]; then
    echo "Usage: $0 SERIAL MODEL..." >&2
    exit 2
fi
serial=$1
shift
jni="$ROOT/app/src/main/jniLibs/arm64-v8a"
cc=${ANDROID_CC:-${ANDROID_NDK_HOME:?Set ANDROID_NDK_HOME or ANDROID_CC}/toolchains/llvm/prebuilt/${NDK_HOST_TAG:-linux-x86_64}/bin/aarch64-linux-android28-clang}
mkdir -p "$ROOT/build/small-models"
artifact_dir=$(mktemp -d "$ROOT/build/small-models/run.XXXXXX")
echo "Results in $artifact_dir"
. "$ROOT/scripts/uat-display.sh"
"$cc" -O2 "$ROOT/scripts/small-model-probe.c" -L"$jni" -ltensorfold_vulkan -Wl,-rpath,'$ORIGIN' -o "$artifact_dir/small-model-probe"
remote=/data/local/tmp/lf-uat35
adb -s "$serial" shell mkdir -p "$remote"
adb -s "$serial" push "$artifact_dir/small-model-probe" "$jni/libtensorfold_vulkan.so" "$remote/"
status=0
python3 "$ROOT/scripts/benchmark-small-models.py" "$serial" "$artifact_dir/results.jsonl" \
    "$@" || status=$?
if [ -s "$artifact_dir/results.jsonl" ]; then
    python3 "$ROOT/scripts/summarize-small-models.py" "$artifact_dir/results.jsonl" > "$artifact_dir/results.csv"
fi
finish_display
trap - EXIT HUP INT TERM
if [ "$restore_failed" -ne 0 ]; then exit 1; fi
exit "$status"
