#!/usr/bin/env bash
# Complete installed-phone HumanEval run. Vary only model, effort, prompt and cohort.
set -euo pipefail
cd "$(dirname "$0")/../.."
if [[ ${1:-} == --help || ${1:-} == -h ]]; then
  printf '%s\n' 'Usage: ANDROID_SERIAL=<serial> scripts/benchmarks/run-humaneval.sh [options]' \
    '  --serial <serial>       ADB serial, also accepted through ANDROID_SERIAL' \
    '  --model <id>            Advertised model ID, default qwen4-coder' \
    '  --effort <level>        low (default), off, high, xhigh, default (server), omit (no effort field)' \
    '  --prompt-file <path>    System prompt text, /dev/null means none' \
    '  --subset <name>         pilot, reserve or slow, default all' \
    '  --run-dir <path>        Persistent evidence directory' \
    '  --apk <path>            APK to verify against the installed package'
  exit 0
fi
serial=${ANDROID_SERIAL:-}
effort=${S26_REASONING_EFFORT:-low}
model=${S26_MODEL:-qwen4-coder}
prompt_file=${S26_PROMPT_FILE:-scripts/benchmarks/prompts/coder-short.txt}
subset=${S26_SUBSET:-}
run_dir=${S26_RUN_DIR:-}
apk=${S26_APK:-}
while (($#)); do
  case "$1" in
    --serial) serial=$2; shift 2 ;;
    --model) model=$2; shift 2 ;;
    --effort) effort=$2; shift 2 ;;
    --prompt-file) prompt_file=$2; shift 2 ;;
    --subset) subset=$2; shift 2 ;;
    --run-dir) run_dir=$2; shift 2 ;;
    --apk) apk=$2; shift 2 ;;
    *) echo "Unknown option: $1" >&2; exit 2 ;;
  esac
done
[[ -n "$serial" ]] || { echo "Specify --serial or ANDROID_SERIAL" >&2; exit 2; }
export ANDROID_SERIAL=$serial S26_REASONING_EFFORT=$effort S26_MODEL=$model
export S26_PROMPT_FILE=$prompt_file S26_SUBSET=$subset
[[ -n "$run_dir" ]] && export S26_RUN_DIR=$run_dir
[[ -n "$apk" ]] && export S26_APK=$apk
printf 'HumanEval configuration\nmodel=%s\neffort=%s\nprompt_file=%s\nsubset=%s\n' \
  "$model" "$effort" "$prompt_file" "${subset:-all}"
exec scripts/benchmarks/s26-coder-default-humaneval.sh
