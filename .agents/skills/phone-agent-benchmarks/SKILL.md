---
name: phone-agent-benchmarks
description: Run and inspect official coding or terminal-agent benchmarks against the installed LocalFrontier phone model using a remote Harbor host.
---

# Phone agent benchmarks

Use the installed phone API, not a different local or cloud model. Run individual official tasks with `scripts/benchmarks/phone-terminal-bench.py`; run an oracle first when validating a new task/environment. The task name is a dataset include filter, not a Harbor registry task ID. On this fleet Miryam has Harbor at `~/qwen-benchmark-venv/bin/harbor` and rootless Podman. Existing ADB forwarding is usually `adb -s 192.168.4.26:34283 forward tcp:18765 tcp:8765`; verify the device, selected model, listener and authentication first. Read the API key from a private file and never print it. Do not expose the tunnel beyond loopback.

Example, after the phone listener and ADB forward are ready:

```sh
python3 scripts/benchmarks/phone-terminal-bench.py --agent oracle --task adaptive-rejection-sampler
python3 scripts/benchmarks/phone-terminal-bench.py --task adaptive-rejection-sampler --key-file /path/to/private/key
python3 scripts/benchmarks/phone-bench-report.py /home/green/qwen-official-bench/runs/RUN_ID
```

Each run writes a separate evidence directory on the remote host with a Harbor log, exit status and job artifacts. Model runs create a temporary remote key and a local SSH reverse tunnel and remove both on normal exit or Ctrl-C. Run the command unattended or redirect its output to a file; use the report command to inspect results, and consult `jobs/**/result.json`, verifier rewards, logs and trajectory when needed. The oracle result validates the environment only; it is not a model score. Report failed setup, incomplete and timed-out trials separately from graded task failures, and identify benchmark version, task, agent, device and model. Never claim a full benchmark score from a subset. Preserve running jobs and clean up only resources created by the particular run.

Miryam's rootless Podman has occasionally failed its preflight or container cleanup with a rootless network permission error. Inspect the exact container and logs before recovery; do not reset the shared Podman store or stop unrelated workloads. Phone inference can take minutes; check the app's thinking indicator and trial logs before calling a run stalled.

If a task image lacks tmux and Harbor's installation times out, a prepared copy of `adaptive-rejection-sampler` is at `/home/green/qwen-official-bench/prepared/adaptive-rejection-sampler` on Miryam. It uses the original task and verifier with a derived image `localhost/qwen-tbench-ars:with-terminal-tools` containing tmux and asciinema. Pass that absolute path as `--remote-task-path` and state the environment change in results. Revalidate with an oracle after changing an image or task.

To recreate that prepared copy, run `scripts/benchmarks/prepare-ars-task.sh ORIGINAL_TASK_DIR NEW_TASK_DIR` on the Harbor host with a fetched original task. It refuses to overwrite the target.
