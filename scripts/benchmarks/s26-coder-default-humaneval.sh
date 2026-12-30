#!/usr/bin/env bash
# Run all HumanEval cases with S26+ Coder defaults and an optional effort override, then regrade.
set -euo pipefail
umask 077
cd "$(dirname "$0")/../.."
serial=${ANDROID_SERIAL:-192.168.4.26:42153}
key=${S26_KEY_FILE:-/tmp/qwen-benchmark-key}
dataset=${HUMANEVAL_DATA:-/tmp/emmanuel-humaneval.jsonl.gz}
checkout=${HUMANEVAL_CHECKOUT:-/tmp/localfrontier-official-humaneval}
apk=${S26_APK:-app/build/outputs/apk/github/debug/app-github-debug.apk}
stamp=${S26_REPORT_STAMP:-$(date -u +%Y%m%dT%H%M%SZ)}
effort=${S26_REASONING_EFFORT:-default}
case "$effort" in default|off|low|high|xhigh) ;; *) echo "Invalid effort: $effort" >&2; exit 1 ;; esac
label=coder-default
[[ "$effort" == default ]] || label="coder-$effort"
root=${S26_RUN_DIR:-$HOME/localfrontier-benchmarks/s26-$label-$stamp}
report="docs/benchmarks/s26-humaneval-$stamp-$label.md"
mkdir -p "$root"
printf 'Evidence: %s\nReport: %s\n' "$root" "$report"
apk_hash=$(sha256 -q "$apk")
native_hash=$(unzip -p "$apk" lib/arm64-v8a/libtensorfold_vulkan.so | sha256 -q)
source_hash=$(sha256 -q app/src/main/jniLibs/arm64-v8a/libtensorfold_vulkan.so)
expected_source=$(python3 -c 'import json; print(json.load(open("engine-pin.json"))["library_sha256"])')
[[ "$source_hash" == "$expected_source" ]] || { echo 'Source engine differs from pin' >&2; exit 1; }
package_path=$(adb -s "$serial" shell 'pm path --user 0 com.thinkoff.tensorfold.lab' | tr -d '\r' | sed -n 's/^package://p' | head -1)
installed_hash=$(adb -s "$serial" shell sha256sum "$package_path" | awk '{print $1}')
[[ "$installed_hash" == "$apk_hash" ]] || { echo 'Installed APK differs from requested APK' >&2; exit 1; }
native_dir=$(adb -s "$serial" shell dumpsys package com.thinkoff.tensorfold.lab | tr -d '\r' | sed -n 's/^ *legacyNativeLibraryDir=//p' | head -1)
installed_native=$(adb -s "$serial" shell sha256sum "$native_dir/arm64/libtensorfold_vulkan.so" | awk '{print $1}')
[[ "$installed_native" == "$native_hash" ]] || { echo 'Installed native library differs from APK' >&2; exit 1; }
adb -s "$serial" forward tcp:18765 tcp:8765
python3 scripts/benchmarks/phone_api.py --key-file "$key" --apk > "$root/phone-status.txt"
adb -s "$serial" shell run-as com.thinkoff.tensorfold.lab cat shared_prefs/tf.model.xml > "$root/model-settings.xml"
adb -s "$serial" shell run-as com.thinkoff.tensorfold.lab cat shared_prefs/ChatActivity.xml | python3 -c 'import json,sys,xml.etree.ElementTree as E; root=E.parse(sys.stdin).getroot(); keys=("reasoning.","coder_","thinking_","continue_after_thought_loop","repeat_","callo_","qwen4_decode_mode","fast_mode_q2","expert_cache_"); print(json.dumps({e.attrib["name"]: e.attrib.get("value",e.text) for e in root if e.attrib.get("name","").startswith(keys)},indent=2))' > "$root/coder-settings.json"
if [[ ! -e "$root/harness-commit.txt" ]]; then
  git rev-parse HEAD > "$root/harness-commit.txt"
else
  git rev-parse HEAD >> "$root/resume-commits.txt"
fi
printf 'apk_sha256 %s\npackaged_native_sha256 %s\nsource_native_sha256 %s\n' "$apk_hash" "$native_hash" "$source_hash" > "$root/build-hashes.txt"
printf 'Reasoning effort: %s; max_tokens uses server default; host timeout 7200 seconds.\n' "$effort"
python3 -u scripts/benchmarks/phone-humaneval.py --key-file "$key" --dataset "$dataset" --effort "$effort" --max-tokens 0 --timeout 7200 --all --run-dir "$root/humaneval"
python3 scripts/benchmarks/record-humaneval.py "$root/humaneval" "$report" --apk-sha256 "$apk_hash" --engine-sha256 "$native_hash" --source-engine-sha256 "$source_hash"
HUMANEVAL_STATUS_OUT="$root/official-status.jsonl" bash scripts/benchmarks/official-regrade.sh "$dataset" "$root/humaneval" "$checkout" | tee "$root/official-regrade.log"
python3 - "$root/humaneval/results.jsonl" "$root/official-status.jsonl" "$report" <<'PY'
import json, pathlib, sys
custom = {r['task']: r['status'] == 'passed' for r in map(json.loads, pathlib.Path(sys.argv[1]).read_text().splitlines())}
official = {r['task']: r['passed'] for r in map(json.loads, pathlib.Path(sys.argv[2]).read_text().splitlines())}
if set(custom) != set(official):
    raise SystemExit('Official evaluator returned a different task set')
changed = [t for t in custom if custom[t] != official[t]]
with pathlib.Path(sys.argv[3]).open('a') as out:
    out.write('\nOfficial evaluator regrade: pass@1 **%d/164 (%.2f%%)**; %d per-case outcomes differ from the custom grader. '
              'OpenAI evaluator commit `b9453e8f1865df0a0057a1383767caa400acfbcf`, original tests, 3-second timeout, full-program responses with empty grading prompts; whole-response Markdown fences stripped.\n' % (sum(official.values()), sum(official.values()) / 164 * 100, len(changed)))
print('Official pass@1:', sum(official.values()), '/164; changed cases:', changed)
PY
printf 'Completed; review and commit report %s and its JSON ledger.\n' "$report"
