#!/bin/sh
set -eu
umask 077
cd "$(dirname "$0")"
export ANDROID_SERIAL="${ANDROID_SERIAL:-192.168.4.26:42153}"
apk="${S26_APK:-../../app/build/outputs/apk/github/debug/app-github-debug.apk}"
key="${S26_KEY_FILE:-/tmp/qwen-benchmark-key}"
data="${HUMANEVAL_DATA:-/tmp/emmanuel-humaneval.jsonl.gz}"
prior="${S26_PREVIOUS_RUN:-/tmp/lf-terminal.jRASJjE4}"
root="${S26_FULL_DIR:-$HOME/localfrontier-benchmarks/s26-$(date -u +%Y%m%dT%H%M%SZ)}"
mkdir -p "$root"
echo "Evidence directory $root"
if [ "${S26_SKIP_WAIT:-0}" != 1 ]; then
  echo "Waiting for Terminal-Bench to finish"
  while [ ! -f "$prior/exit" ]; do sleep 15; done
  echo "Terminal-Bench exit $(cat "$prior/exit")"
fi
printf 'APK sha256 '
sha256 -q "$apk"
if [ "${S26_SKIP_INSTALL:-0}" != 1 ]; then adb install -r "$apk"; fi
adb shell monkey -p com.thinkoff.tensorfold.lab 1 >/dev/null
adb forward tcp:18765 tcp:8765
installed=$(adb shell dumpsys package com.thinkoff.tensorfold.lab | sed -n 's/^ *legacyNativeLibraryDir=//p' | head -1 | tr -d '\r')
[ -n "$installed" ]
adb shell sha256sum "$installed/arm64/libtensorfold_vulkan.so" > "$root/installed-engine.sha256"
source_expected=$(sed -n 's/.*"library_sha256": *"\([0-9a-f]*\)".*/\1/p' ../../engine-pin.json)
source_actual=$(sha256 -q ../../app/src/main/jniLibs/arm64-v8a/libtensorfold_vulkan.so)
[ "$source_actual" = "$source_expected" ] || { echo "Source library does not match pin"; exit 1; }
expected=$(unzip -p "$apk" lib/arm64-v8a/libtensorfold_vulkan.so | sha256 -q)
actual=$(awk '{print $1}' "$root/installed-engine.sha256")
[ "$actual" = "$expected" ] || { echo "Engine hash mismatch $actual != $expected"; exit 1; }
echo "Pinned source verified $source_actual, installed APK engine verified $actual"
python3 phone_api.py --key-file "$key"
echo 'Retrying HumanEval/132 at xhigh'
python3 -u phone-humaneval.py --key-file "$key" --dataset "$data" --cases 132 --effort xhigh --run-dir "$root/xhigh-132" || echo 'xhigh run needs attention'
echo 'Starting complete HumanEval at off'
python3 -u phone-humaneval.py --key-file "$key" --dataset "$data" --all --effort off --run-dir "$root/humaneval-off"
echo 'Full HumanEval complete'
exec tail -f "$root/humaneval-off/results.jsonl"
