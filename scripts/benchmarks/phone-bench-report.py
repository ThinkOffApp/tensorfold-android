#!/usr/bin/env python3
"""Inspect or follow one phone-terminal-bench run on the Harbor host."""
import argparse
import json
from pathlib import Path
import shlex
import subprocess
import sys
import time


def resolve_run(name):
    base = Path.home() / "qwen-official-bench/runs"
    if name == "latest":
        runs = sorted(p for p in base.glob("????????T??????Z-????????") if p.is_dir())
        if not runs:
            raise SystemExit(f"No runs under {base}")
        return runs[-1]
    root = Path(name)
    if not root.is_absolute():
        root = base / root
    if not root.is_dir():
        raise SystemExit(f"Missing run directory {root}")
    return root


def read_json(path, errors):
    try:
        return json.loads(path.read_text())
    except FileNotFoundError:
        return {}
    except (OSError, ValueError) as exc:
        errors.append(f"{path}: {exc}")
        return {}


def trial_summary(trial, traceback):
    errors = []
    path = trial / "result.json"
    result = read_json(path, errors)
    config = result.get("config") or read_json(trial / "config.json", errors)
    agent = config.get("agent") or {}
    error = result.get("exception_info")
    if error and not traceback:
        error = {key: error.get(key) for key in ("exception_type", "exception_message")}
    row = dict(task=result.get("task_name") or trial.name.split("__")[0],
               trial=trial.name, agent=agent.get("name"), model=agent.get("model_name"),
               verifier_result=result.get("verifier_result"), exception_info=error,
               result=str(path) if result else None)
    # Harbor can spend minutes collecting artifacts and tearing down Podman.
    # Keep these early files distinct from the authoritative result.json.
    if not result:
        exception = trial / "exception.txt"
        reward = trial / "verifier/reward.txt"
        if exception.is_file():
            detail = exception.read_text(errors="replace").strip()
            if detail:
                row["pending_exception"] = detail if traceback else detail.splitlines()[-1]
        if reward.is_file():
            row["pending_reward"] = reward.read_text().strip()
    trajectory = read_json(trial / "agent/trajectory.json", errors)
    if trajectory:
        steps = trajectory.get("steps") or []
        metrics = trajectory.get("final_metrics") or {}
        row.update(agent_turns=sum(step.get("source") == "agent" for step in steps),
                   tool_calls=sum(len(step.get("tool_calls") or []) for step in steps),
                   observations=sum(len((step.get("observation") or {}).get("results") or [])
                                    for step in steps),
                   completion_tokens=metrics.get("total_completion_tokens"))
    if errors:
        row["read_errors"] = errors
    return row


def snapshot(root, traceback):
    exit_file = root / "exit"
    code = exit_file.read_text().strip() if exit_file.exists() else ""
    trials = {p.parent for name in ("config.json", "result.json", "trial.log", "exception.txt")
              for p in (root / "jobs").glob("*/*/" + name)}
    rows = [trial_summary(trial, traceback) for trial in sorted(trials)]
    lines = ["harbor exit (process only): " + (code or "pending")]
    lines.extend(json.dumps(row, ensure_ascii=False) for row in rows)
    if not rows:
        lines.append("No trials found. Check harbor.log." if code else "Waiting for trial setup.")
    return "\n".join(lines), bool(code), bool(rows) and all(row["result"] for row in rows)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("run_directory", help="Absolute path, run ID or latest")
    parser.add_argument("--host", default="miryam")
    parser.add_argument("--local", action="store_true", help="Read files here without SSH")
    parser.add_argument("--traceback", action="store_true", help="Include full exception details")
    mode = parser.add_mutually_exclusive_group()
    mode.add_argument("--watch", action="store_true", help="Print changes through process exit")
    mode.add_argument("--wait", action="store_true", help="Wait silently for trial results or process exit")
    parser.add_argument("--interval", type=int, default=5, help="Seconds between checks")
    parser.add_argument("--timeout", type=int, default=3600, help="Maximum seconds to follow a run")
    args = parser.parse_args()
    if min(args.interval, args.timeout) <= 0:
        parser.error("interval and timeout must be positive")
    if not args.local:
        # Run this same file over one SSH connection. Nothing to install remotely.
        command = shlex.join(["python3", "-u", "-", "--local", *sys.argv[1:]])
        return subprocess.run(["ssh", "-o", "BatchMode=yes", "-o", "ConnectTimeout=10",
                               args.host, command], input=Path(__file__).read_bytes()).returncode

    root = resolve_run(args.run_directory)
    print("run:", root, flush=True)
    previous = None
    deadline = time.monotonic() + args.timeout
    while True:
        report, exited, complete = snapshot(root, args.traceback)
        done = exited or (complete if args.wait else not args.watch)
        remaining = deadline - time.monotonic()
        if report != previous and (not args.wait or done or remaining <= 0):
            print(report, flush=True)
            previous = report
        if done:
            return 0 if complete or not (args.wait or args.watch) else 1
        if remaining <= 0:
            print("Report timed out. The benchmark was left running.", file=sys.stderr)
            return 124
        time.sleep(min(remaining, args.interval))


if __name__ == "__main__":
    raise SystemExit(main())
