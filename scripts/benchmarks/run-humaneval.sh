#!/usr/bin/env bash
# Complete installed-phone HumanEval run. Vary only model, effort, prompt and cohort.
set -euo pipefail
cd "$(dirname "$0")/../.."
if [[ ${1:-} == --help || ${1:-} == -h ]]; then
  exec python3 scripts/benchmarks/phone-humaneval.py --help
fi
serial=${ANDROID_SERIAL:?Set ANDROID_SERIAL to the installed phone}
export S26_SUBSET=${S26_SUBSET:-}
export S26_REASONING_EFFORT=${S26_REASONING_EFFORT:-low}
export S26_MODEL=${S26_MODEL:-qwen4-coder}
export S26_PROMPT_FILE=${S26_PROMPT_FILE:-scripts/benchmarks/prompts/coder-short.txt}
printf 'HumanEval configuration\nmodel=%s\neffort=%s\nprompt_file=%s\nsubset=%s\n' \
  "$S26_MODEL" "$S26_REASONING_EFFORT" "$S26_PROMPT_FILE" "${S26_SUBSET:-all}"
exec scripts/benchmarks/s26-coder-default-humaneval.sh "$@"
