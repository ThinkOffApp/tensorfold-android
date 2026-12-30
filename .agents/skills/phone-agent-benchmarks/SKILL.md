---
name: phone-agent-benchmarks
description: Run and inspect official coding or terminal-agent benchmarks against the installed LocalFrontier phone model using a remote Harbor host.
---

# Phone agent benchmarks

Run these commands from the tensorfold-android repository root. Check the device behind
the ADB forward with `python3 scripts/benchmarks/phone_api.py --apk --key-file /path/to/private/key`.
Omit both options during a run for a quick view of the app version, battery and recent request
events. The device helper reads only the forwarded phone and does not generate model tokens.

For a short coding check run `python3 scripts/benchmarks/phone-humaneval.py --reference` and then
`python3 scripts/benchmarks/phone-humaneval.py --key-file /path/to/private/key` from the repository root.
The default sample uses HumanEval 0, 1, 10, 57 and 132 with one full-source chat response per task and
reasoning off. These are selected tasks with original tests, not a suite-wide pass@1 estimate.
Supply `--cases 0 10` to select IDs or `--dataset /path/to/HumanEval.jsonl.gz` to use a cached dataset.
The runner checks the dataset digest and grades code on Miryam in disposable rootless containers
using a cached `docker.io/library/python:3.12-slim` image with networking disabled.
Keep model trials sequential. Save the printed run directory for results.jsonl, answers and grader logs.

Use the installed phone API, not a different local or cloud model. Run individual official tasks with `scripts/benchmarks/phone-terminal-bench.py`; run an oracle first when validating a new task/environment. The task name is a dataset include filter, not a Harbor registry task ID. On this fleet Miryam has Harbor at `~/qwen-benchmark-venv/bin/harbor` and rootless Podman. Existing ADB forwarding is usually `adb -s 192.168.4.26:34283 forward tcp:18765 tcp:8765`; verify the device, selected model, listener and authentication first. Read the API key from a private file and never print it. Do not expose the tunnel beyond loopback.

Example, after the phone listener and ADB forward are ready:

```sh
python3 scripts/benchmarks/phone-terminal-bench.py --agent oracle --task adaptive-rejection-sampler
python3 scripts/benchmarks/phone-terminal-bench.py --task adaptive-rejection-sampler --key-file /path/to/private/key
python3 scripts/benchmarks/phone-bench-report.py latest --watch
```

Use the report command from a second terminal. It accepts an absolute run directory, a run ID,
or `latest` (resolved once at startup). Omit `--watch` for one snapshot, add `--traceback` for
exception details or use `--local` with a local copy. The progress fields count completed agent
turns and recorded observations. No change during a long generation is normal.

Queue another benchmark behind a single-task run with the exact ID printed by the launcher.
The wait succeeds when a trial result exists, including a result with a failed verifier or
agent exception. It exits 1 if the process exits without a trial result and 124 on timeout.
Check verifier rewards separately. Waiting never stops the benchmark.

```sh
python3 scripts/benchmarks/phone-bench-report.py RUN_ID --wait --timeout 1800 &&
  python3 scripts/benchmarks/phone-humaneval.py --key-file /path/to/private/key
```

Each run writes a separate evidence directory on the remote host with a Harbor log, exit status and job artifacts. Model runs create a temporary remote key and a local SSH reverse tunnel and remove both on normal exit or Ctrl-C. Run the command unattended or redirect its output to a file; use the report command to inspect results, and consult `jobs/**/result.json`, verifier rewards, logs and trajectory when needed. The oracle result validates the environment only; it is not a model score. Report failed setup, incomplete and timed-out trials separately from graded task failures, and identify benchmark version, task, agent, device and model. Never claim a full benchmark score from a subset. Preserve running jobs and clean up only resources created by the particular run.

Miryam's rootless Podman has occasionally failed its preflight or container cleanup with a rootless network permission error. Inspect the exact container and logs before recovery; do not reset the shared Podman store or stop unrelated workloads. Phone inference can take minutes; check the app's thinking indicator and trial logs before calling a run stalled.

If a task image lacks tmux and Harbor's installation times out, a prepared copy of `adaptive-rejection-sampler` is at `/home/green/qwen-official-bench/prepared/adaptive-rejection-sampler` on Miryam. It uses the original task and verifier with a derived image `localhost/qwen-tbench-ars:with-terminal-tools` containing tmux and asciinema. Pass that absolute path as `--remote-task-path` and state the environment change in results. Revalidate with an oracle after changing an image or task.

To recreate that prepared copy, run `scripts/benchmarks/prepare-ars-task.sh ORIGINAL_TASK_DIR NEW_TASK_DIR` on the Harbor host with a fetched original task. It refuses to overwrite the target.
