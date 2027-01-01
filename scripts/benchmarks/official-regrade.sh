#!/usr/bin/env bash
# Regrade a complete saved full-program run using the pinned official evaluator.
set -euo pipefail
if [[ $# -ne 3 ]]; then
  echo "Usage: $0 DATASET RUN_DIR OFFICIAL_EVALUATOR_CHECKOUT" >&2
  exit 2
fi
dataset=$1
run_dir=$2
checkout=$3
if [[ -e "$run_dir/no-regrade" ]]; then
  echo 'Regrade disabled for this run.' >&2
  exit 1
fi
host=${HUMANEVAL_GRADER_HOST:-miryam}
image=${HUMANEVAL_GRADER_IMAGE:-localhost/localfrontier-humaneval-eval:1}
expected=b9453e8f1865df0a0057a1383767caa400acfbcf
[[ $(git -C "$checkout" rev-parse HEAD) == "$expected" ]] || { echo 'Wrong evaluator revision' >&2; exit 1; }
git -C "$checkout" diff --quiet -- human_eval || { echo 'Evaluator checkout is modified' >&2; exit 1; }
[[ -z $(git -C "$checkout" ls-files --others --exclude-standard -- human_eval) ]] || { echo 'Evaluator checkout contains untracked files' >&2; exit 1; }
case "$image" in *[!a-zA-Z0-9._/:@-]*|'') echo 'Invalid image name' >&2; exit 1;; esac
root=$(mktemp -d "${TMPDIR:-/tmp}/localfrontier-official-regrade.XXXXXXXX")
python3 "$(dirname "$0")/prepare-official-regrade.py" "$dataset" "$run_dir" "$root/bundle"
cp -R "$checkout/human_eval" "$root/bundle/"
remote=$(ssh -o BatchMode=yes "$host" 'mktemp -d "${TMPDIR:-/tmp}/localfrontier-eval.XXXXXXXX"')
case "$remote" in /*[!a-zA-Z0-9._/-]*|'') echo 'Invalid remote temporary path' >&2; exit 1;; esac
tar -C "$root/bundle" -cf - . | ssh -o BatchMode=yes "$host" "tar -C '$remote' -xf -"
echo "Private results: $root; remote bundle: $remote"
ssh -o BatchMode=yes "$host" "podman run --rm --pull=never --network=none --read-only --tmpfs /tmp:rw,nosuid,nodev,size=128m --cap-drop=all --security-opt=no-new-privileges --pids-limit=128 --memory=768m --cpus=1 -v '$remote:/work:rw' -w /work '$image' python -c 'from human_eval.evaluation import evaluate_functional_correctness; print(evaluate_functional_correctness(\"/work/samples.jsonl\", k=[1], n_workers=1, timeout=3.0, problem_file=\"/work/problems.jsonl\"))'"
ssh -o BatchMode=yes "$host" "cat '$remote/samples.jsonl_results.jsonl'" > "$root/samples.jsonl_results.jsonl"
echo "Official evaluator output saved privately at $root/samples.jsonl_results.jsonl"
if [[ -n ${HUMANEVAL_STATUS_OUT:-} ]]; then
    python3 - "$root/samples.jsonl_results.jsonl" "$HUMANEVAL_STATUS_OUT" <<'PY'
import json, pathlib, sys
rows = [json.loads(line) for line in pathlib.Path(sys.argv[1]).read_text().splitlines()]
if len(rows) != 164 or len({r['task_id'] for r in rows}) != 164:
    raise SystemExit('Official result set is incomplete')
path = pathlib.Path(sys.argv[2])
path.write_text(''.join(json.dumps({'task': r['task_id'], 'passed': r['passed']}) + '\n' for r in rows))
print(f'Sanitized official outcomes: {path}')
PY
fi
