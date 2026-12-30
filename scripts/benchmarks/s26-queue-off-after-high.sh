#!/usr/bin/env bash
# Wait for a complete official regrade before starting the comparable Off run.
set -euo pipefail
umask 077
cd "$(dirname "$0")/../.."
high=${S26_HIGH_RUN_DIR:?Set S26_HIGH_RUN_DIR to the High run evidence directory}
export S26_REASONING_EFFORT=off
printf 'Waiting for 164 High results and 164 official regrades in %s\n' "$high"
while ! python3 - "$high" <<'PY'
import json, pathlib, sys
root = pathlib.Path(sys.argv[1])
try:
    results = [json.loads(line) for line in (root / 'humaneval/results.jsonl').read_text().splitlines()]
    official = [json.loads(line) for line in (root / 'official-status.jsonl').read_text().splitlines()]
    latest = {row['task']: row for row in results}
    tasks = {task for task, row in latest.items() if row['status'] in ('passed', 'failed', 'empty')}
    regraded = {row['task'] for row in official}
    assert len(latest) == len(tasks) == len(official) == len(regraded) == 164
    assert tasks == regraded
except (OSError, ValueError, KeyError, AssertionError):
    sys.exit(1)
PY
do
    sleep 60
done
printf 'High run and official regrade complete; starting Off run.\n'
exec bash scripts/benchmarks/s26-coder-default-humaneval.sh
