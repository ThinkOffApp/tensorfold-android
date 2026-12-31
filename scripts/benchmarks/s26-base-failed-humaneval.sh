#!/usr/bin/env bash
# Retest the completed High run's failed tasks with the selected non-abliterated model.
set -euo pipefail
umask 077
cd "$(dirname "$0")/../.."
source_run=${S26_HIGH_RUN_DIR:?Set S26_HIGH_RUN_DIR to the completed High run directory}
serial=${ANDROID_SERIAL:-192.168.4.26:42153}
key=${S26_KEY_FILE:-/tmp/qwen-benchmark-key}
dataset=${HUMANEVAL_DATA:-/tmp/emmanuel-humaneval.jsonl.gz}
checkout=${HUMANEVAL_CHECKOUT:-/tmp/localfrontier-official-humaneval}
root=${S26_BASE_RUN_DIR:-$HOME/localfrontier-benchmarks/s26-base-failures-$(date -u +%Y%m%dT%H%M%SZ)}
mkdir -p "$root"
adb -s "$serial" shell run-as com.thinkoff.tensorfold.lab cat shared_prefs/tf.model.xml > "$root/model-settings.xml"
python3 - "$root/model-settings.xml" <<'PY'
import sys, xml.etree.ElementTree as ET
root = ET.parse(sys.argv[1]).getroot()
selected = next((n.text for n in root if n.get('name') == 'selected'), None)
if selected != 'qwen4-v35-nvfp4':
    raise SystemExit(f'Expected non-abliterated qwen4-v35-nvfp4, selected: {selected!r}')
PY
python3 - "$source_run/humaneval/results.jsonl" "$root/selected-cases.txt" <<'PY'
import json, pathlib, sys
rows = {r['task']: r for r in map(json.loads, pathlib.Path(sys.argv[1]).read_text().splitlines())}
expected = {f'HumanEval/{i}' for i in range(164)}
if set(rows) != expected or any(r['status'] not in ('passed', 'failed', 'empty') for r in rows.values()):
    raise SystemExit('High run is not complete; refusing to select an incomplete failure set')
cases = [str(i) for i in range(164) if rows[f'HumanEval/{i}']['status'] != 'passed']
if not cases:
    raise SystemExit('No failed or empty High answers to retest')
pathlib.Path(sys.argv[2]).write_text('\n'.join(cases) + '\n')
print(f'Selected {len(cases)} failed or empty tasks from the High run')
PY
adb -s "$serial" forward tcp:18765 tcp:8765
mapfile -t cases < "$root/selected-cases.txt"
printf 'Evidence: %s\n' "$root"
python3 -u scripts/benchmarks/phone-humaneval.py --key-file "$key" --dataset "$dataset" \
    --official-checkout "$checkout" --effort high --max-tokens 0 --timeout 7200 \
    --cases "${cases[@]}" --run-dir "$root/humaneval"
