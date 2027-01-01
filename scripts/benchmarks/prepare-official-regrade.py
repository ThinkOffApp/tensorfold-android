#!/usr/bin/env python3
"""Adapt saved full-program answers for the original HumanEval evaluator.

The evaluator normally concatenates the problem prompt and a completion. Our
saved answers are complete programs, so only the grading copy of each prompt
is made empty; task IDs, tests, and entry points are unchanged.
"""
import argparse
import gzip
import hashlib
import json
from pathlib import Path
import re

DATASET_SHA = 'b796127e635a67f93fb35c04f4cb03cf06f38c8072ee7cee8833d7bee06979ef'


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('dataset', type=Path)
    p.add_argument('run_dir', type=Path)
    p.add_argument('output_dir', type=Path)
    args = p.parse_args()
    data = args.dataset.read_bytes()
    if hashlib.sha256(data).hexdigest() != DATASET_SHA:
        p.error('unexpected dataset hash')
    problems = [json.loads(line) for line in gzip.decompress(data).splitlines()]
    if len(problems) != 164 or {x['task_id'] for x in problems} != {f'HumanEval/{i}' for i in range(164)}:
        p.error('expected exactly 164 distinct HumanEval problems')
    manifest = json.loads((args.run_dir / 'run.json').read_text())
    if manifest['cases'] != list(range(164)) or manifest['dataset_sha256'] != DATASET_SHA:
        p.error('run manifest does not match the full dataset')
    rows = {}
    for line in (args.run_dir / 'results.jsonl').read_text().splitlines():
        row = json.loads(line)
        rows[row['task']] = row
    if set(rows) != {x['task_id'] for x in problems} or any(r['status'] not in {'passed', 'failed', 'empty'} for r in rows.values()):
        p.error('run is incomplete or includes infrastructure errors')
    args.output_dir.mkdir(parents=True, exist_ok=False, mode=0o700)
    with (args.output_dir / 'problems.jsonl').open('w') as pf, (args.output_dir / 'samples.jsonl').open('w') as sf:
        for problem in problems:
            task = problem['task_id']
            source = (args.run_dir / task.split('/')[1] / 'answer.txt').read_text()
            match = re.fullmatch(r'\s*```(?:python|py)?\s*\n(.*?)\n```\s*', source, re.S | re.I)
            if match:
                source = match[1]
            problem['prompt'] = ''
            pf.write(json.dumps(problem) + '\n')
            sf.write(json.dumps({'task_id': task, 'completion': source}) + '\n')
    print(f'Prepared {len(problems)} answers; generated programs remain private in {args.output_dir}')


if __name__ == '__main__':
    main()
