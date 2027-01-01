#!/usr/bin/env bash
# Run all HumanEval cases with S26+ Coder defaults and the official evaluator.
set -euo pipefail
umask 077
cd "$(dirname "$0")/../.."
serial=${ANDROID_SERIAL:-}
# Keep an empty selector valid and fail before collecting evidence if ADB sees multiple devices.
if [[ -z "$serial" ]]; then adb -s "$serial" get-state >/dev/null; fi
key=${S26_KEY_FILE:-/tmp/qwen-benchmark-key}
dataset=${HUMANEVAL_DATA:-/tmp/emmanuel-humaneval.jsonl.gz}
checkout=${HUMANEVAL_CHECKOUT:-/tmp/localfrontier-official-humaneval}
apk=${S26_APK:-app/build/outputs/apk/github/debug/app-github-debug.apk}
stamp=${S26_REPORT_STAMP:-$(date -u +%Y%m%dT%H%M%SZ)}
effort=${S26_REASONING_EFFORT:-low}
model=${S26_MODEL:-qwen4-coder}
prompt_file=${S26_PROMPT_FILE:-}
case "$effort" in default|omit|off|low|high|xhigh) ;; *) echo "Invalid effort: $effort" >&2; exit 1 ;; esac
label=${model//\//_}-$effort
if [[ -n "$prompt_file" ]]; then
  label="$label-$(basename "$prompt_file" .txt)"
fi
selection=(--all)
if [[ -n ${S26_SUBSET:-} ]]; then
  profile=${S26_PROMPT_PROFILE:-coder}
  case "$S26_SUBSET" in pilot|reserve|slow) ;; *) echo 'Invalid diagnostic group' >&2; exit 2 ;; esac
  case "$profile" in control|coder|review|server) ;; *) echo 'Invalid prompt profile' >&2; exit 2 ;; esac
  label="$label-$S26_SUBSET-$profile"
  selection=(--subset "$S26_SUBSET" --prompt-profile "$profile" --sample-device "$serial")
fi
[[ -n "$prompt_file" ]] && selection+=(--prompt-file "$prompt_file")
selection+=(--model "$model")
root=${S26_RUN_DIR:-$HOME/localfrontier-benchmarks/s26-$label-$stamp}
report="docs/benchmarks/s26-humaneval-$stamp-$label.md"
mkdir -p "$root"
printf 'Evidence: %s\n' "$root"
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
printf 'apk_sha256 %s\npackaged_native_sha256 %s\nsource_native_sha256 %s\n' "$apk_hash" "$native_hash" "$source_hash" > "$root/build-hashes.pending"
if [[ -e "$root/build-hashes.txt" ]] && ! cmp -s "$root/build-hashes.txt" "$root/build-hashes.pending"; then
  echo 'Cannot resume with a different APK or engine' >&2
  exit 1
fi
mv "$root/build-hashes.pending" "$root/build-hashes.txt"
adb -s "$serial" forward tcp:18765 tcp:8765
python3 scripts/benchmarks/phone_api.py --key-file "$key" --apk > "$root/phone-status.txt"
adb -s "$serial" shell run-as com.thinkoff.tensorfold.lab cat shared_prefs/tf.model.xml > "$root/model-settings.xml"
adb -s "$serial" shell run-as com.thinkoff.tensorfold.lab cat shared_prefs/ChatActivity.xml | python3 -c 'import json,sys,xml.etree.ElementTree as E; root=E.parse(sys.stdin).getroot(); keys=("reasoning.","coder_","thinking_","continue_after_thought_loop","repeat_","callo_","qwen4_decode_mode","fast_mode_q2","expert_cache_"); print(json.dumps({e.attrib["name"]: e.attrib.get("value",e.text) for e in root if e.attrib.get("name","").startswith(keys)},indent=2))' > "$root/coder-settings.json"
if [[ ! -e "$root/harness-commit.txt" ]]; then
  git rev-parse HEAD > "$root/harness-commit.txt"
else
  git rev-parse HEAD >> "$root/resume-commits.txt"
fi
printf 'Reasoning effort: %s; max_tokens uses server default; host timeout 7200 seconds.\n' "$effort"
python3 -u scripts/benchmarks/phone-humaneval.py --key-file "$key" --dataset "$dataset" --official-checkout "$checkout" --effort "$effort" --max-tokens 0 --timeout 7200 "${selection[@]}" --run-dir "$root/humaneval"
if [[ -n ${S26_SUBSET:-} ]]; then
  python3 scripts/benchmarks/coder_trials.py "$root/humaneval" | tee "$root/diagnostic.json"
  exit 0
fi
python3 scripts/benchmarks/record-humaneval.py "$root/humaneval" "$report" --apk-sha256 "$apk_hash" --engine-sha256 "$native_hash" --source-engine-sha256 "$source_hash"
printf 'Completed; review and commit report %s and its JSON ledger.\n' "$report"
