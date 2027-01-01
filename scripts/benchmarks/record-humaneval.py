#!/usr/bin/env python3
"""Record a completed, single-sample HumanEval run without private transcripts."""
import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import re
import time


def read_run(root):
    manifest = json.loads((root / 'run.json').read_text())
    if manifest['cases'] != list(range(164)):
        raise ValueError('expected the complete 164-case HumanEval dataset')
    rows = {}
    for line in (root / 'results.jsonl').read_text().splitlines():
        try:
            row = json.loads(line)
        except json.JSONDecodeError:
            continue  # The harness may be appending its last line.
        rows[row['task']] = row
    expected = {f'HumanEval/{i}' for i in range(164)}
    if set(rows) != expected or any(r['status'] not in {'passed', 'failed', 'empty'} for r in rows.values()):
        return manifest, None
    if any(r.get('model') != manifest['model'] for r in rows.values()):
        raise ValueError('result model does not match run manifest')
    return manifest, [rows[f'HumanEval/{i}'] for i in range(164)]


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('run_dir', type=Path)
    p.add_argument('output', type=Path)
    p.add_argument('--apk-sha256', required=True)
    p.add_argument('--engine-sha256', required=True)
    p.add_argument('--source-engine-sha256', required=True)
    p.add_argument('--watch', action='store_true')
    args = p.parse_args()
    for value in (args.apk_sha256, args.engine_sha256, args.source_engine_sha256):
        if len(value) != 64 or any(c not in '0123456789abcdef' for c in value):
            p.error('hashes must be lowercase SHA-256 values')
    while True:
        manifest, rows = read_run(args.run_dir)
        if rows is not None:
            break
        if not args.watch:
            p.error('run is incomplete or includes infrastructure/grader errors')
        time.sleep(30)
    counts = Counter(r['status'] for r in rows)
    failed = ', '.join(r['task'].split('/')[1] for r in rows if r['status'] == 'failed') or 'none'
    empty = ', '.join(r['task'].split('/')[1] for r in rows if r['status'] == 'empty') or 'none'
    finishes = ', '.join(f'{k}: {v}' for k, v in sorted(Counter(str(r.get('finish', 'unknown')) for r in rows).items()))
    profile = manifest.get('advertised_profile', {})
    effort = manifest['effort']
    if effort == 'default':
        effort += ' (advertised: ' + str(profile.get('default_reasoning_effort', 'unknown')) + ')'
    budget = manifest.get('max_tokens', 1536)
    if budget == 'server_default':
        budget = 'server default (advertised: ' + str(profile.get('max_output_tokens', 'unknown')) + ')'
    errors = Counter()
    for row in rows:
        if row['status'] != 'failed':
            continue
        log = args.run_dir / row['task'].split('/')[1] / 'grade.log'
        match = re.search(r'^TEST_ERROR (\w+)', log.read_text(), re.M) if log.exists() else None
        errors[match.group(1) if match else 'unavailable'] += 1
    error_summary = ', '.join(f'{k}: {v}' for k, v in sorted(errors.items())) or 'none'
    evaluator = manifest.get('evaluator', 'custom isolated grader')
    ledger = [{'task': r['task'], 'status': r['status'], 'seconds': r.get('seconds'),
               'finish': r.get('finish'), 'usage': r.get('usage')} for r in rows]
    ledger_path = args.output.with_suffix('.json')
    payload = (json.dumps({'manifest': manifest, 'results': ledger}, indent=2) + '\n').encode()
    report = f'''# S26+ HumanEval, 2026-12-30

One sample per task, graded against the HumanEval tests: **{counts['passed']}/164 passed ({counts['passed'] / 164 * 100:.2f}%)**; {counts['failed']} failed, {counts['empty']} empty. This is a single-sample result, not a repeated-sampling estimate or a coding-agent benchmark.

- Model alias: `{manifest['model']}`; reasoning effort: `{effort}`; maximum output: `{budget}` tokens.
- Device: Galaxy S26+; installed Android GitHub lab build. The exact source commit of the installed APK was not independently recorded.
- Dataset SHA-256: `{manifest['dataset_sha256']}`.
- APK SHA-256: `{args.apk_sha256}`.
- Installed packaged native library SHA-256: `{args.engine_sha256}`.
- Pre-packaging source native library SHA-256: `{args.source_engine_sha256}`. The packaged and source library hashes are recorded separately.
- Harness: `scripts/benchmarks/phone-humaneval.py`; evaluator: {evaluator}, isolated in rootless Podman, with tests from the hashed dataset. A whole-response Python Markdown fence is stripped before grading.
- Prompt asks for a complete Python program, rather than the original completion-only HumanEval protocol. Sampling parameters were not specified in the request, so this score is not directly comparable to results using different prompting or sampling.
- Finish reasons: {finishes}.
- Grader failure categories: {error_summary}. These describe the first observed exception for each failed case, not necessarily its underlying cause.
- Failed task numbers: {failed}. Empty task numbers: {empty}.

The [sanitized per-case ledger]({ledger_path.name}) contains outcomes, timing, finish reasons and reported token usage; it excludes prompts, generated code and credentials. Ledger SHA-256: `{hashlib.sha256(payload).hexdigest()}`. The harness records only the final terminal outcome per case if an infrastructure failure was resumed.
'''
    args.output.parent.mkdir(parents=True, exist_ok=True)
    for path, data in ((ledger_path, payload), (args.output, report.encode())):
        tmp = path.with_suffix(path.suffix + '.tmp')
        tmp.write_bytes(data)
        tmp.replace(path)
    print(f'Recorded {counts["passed"]}/164 in {args.output}', flush=True)


if __name__ == '__main__':
    main()
