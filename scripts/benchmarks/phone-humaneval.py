#!/usr/bin/env python3
"""Single-sample HumanEval chat trials on a forwarded phone, graded in rootless Podman."""
import argparse
import copy
import gzip
import hashlib
import json
from pathlib import Path
import re
import shlex
import shutil
import subprocess
import tempfile
import time
import urllib.request
import urllib.error

from phone_api import phone_request, read_key
from coder_trials import PROMPTS, phone_sample, selected_cases

SOURCE = "https://raw.githubusercontent.com/openai/human-eval/master/data/HumanEval.jsonl.gz"
SHA256 = "b796127e635a67f93fb35c04f4cb03cf06f38c8072ee7cee8833d7bee06979ef"
INSTRUCTION = "Complete the following Python task. Return the full Python source including imports and function definition, without Markdown or explanation.\n\n"
# No credentials, host directories, or network access inside the grading container.
GRADE = ("timeout 45 podman run --rm -i --pull=never --network=none --read-only "
         "--cap-drop=all --security-opt=no-new-privileges --pids-limit=24 "
         "--memory=192m --ulimit=cpu=6:7 --timeout=15 --user=65534:65534 "
         "docker.io/library/python:3.12-slim python -I -B -c ")
CHECK = Path(__file__).with_name("humaneval_check.py").read_text()
OFFICIAL_REV = "b9453e8f1865df0a0057a1383767caa400acfbcf"
OFFICIAL_CHECK = '''import json, sys
payload = json.load(sys.stdin)
namespace = {}
exec(payload["evaluator"], namespace)
result = namespace["check_correctness"](payload["problem"], payload["completion"], 3.0)
print(json.dumps(result))
'''


def request_body(model, prompt, effort, max_tokens, profile="server", system_prompt=None):
    body = dict(model=model, messages=[dict(role="user", content=INSTRUCTION + prompt)])
    if system_prompt is not None:
        if system_prompt:
            body["messages"].insert(0, dict(role="system", content=system_prompt))
        body["use_default_system_prompt"] = False
    elif profile == "control":
        body["use_default_system_prompt"] = False
    elif profile != "server":
        body["messages"].insert(0, dict(role="system", content=PROMPTS[profile]))
    if effort not in ("default", "omit"):  # Non-Qwen4 models may reject reasoning_effort.
        body["reasoning_effort"] = effort
    if max_tokens:
        body["max_tokens"] = max_tokens
    return body


def stable_metadata(metadata):
    value = copy.deepcopy(metadata)
    if isinstance(value.get("advertised_profile"), dict):
        value["advertised_profile"].pop("created", None)
    return value


def grade(host, task, source, path, official=None):
    if official is not None:
        problem = dict(task, prompt="")
        payload = json.dumps(dict(evaluator=official, problem=problem, completion=source))
        cmd = ("timeout 45 podman run --rm -i --pull=never --network=none --read-only "
               "--tmpfs /tmp:rw,nosuid,nodev,size=128m --cap-drop=all "
               "--security-opt=no-new-privileges --pids-limit=128 --memory=768m --cpus=1 "
               "localhost/localfrontier-humaneval-eval:1 python -c " + shlex.quote(OFFICIAL_CHECK))
        proc = subprocess.run(["ssh", "-o", "BatchMode=yes", "-o", "ConnectTimeout=10", host, cmd],
                              input=payload, text=True, capture_output=True, timeout=65)
        path.write_text(proc.stdout + proc.stderr)
        if proc.returncode != 0:
            return "grader_error"
        result = json.loads(proc.stdout)
        if result.get("task_id") != task["task_id"] or not isinstance(result.get("passed"), bool):
            return "grader_error"
        return "passed" if result["passed"] else "failed"
    payload = json.dumps([source, task["test"], task["entry_point"]])
    proc = subprocess.run(["ssh", "-o", "BatchMode=yes", "-o", "ConnectTimeout=10", host,
                           "set -o pipefail; " + GRADE + shlex.quote(CHECK) + " 2>&1 | head -c 8192"],
                          input=payload, text=True, capture_output=True, timeout=65)
    path.write_text(proc.stdout + proc.stderr)
    if proc.returncode == 0 and proc.stdout.rstrip().endswith("TEST_PASS"):
        return "passed"
    if proc.returncode == 1 and re.search(r"^TEST_ERROR ", proc.stdout, re.M):
        return "failed"
    return "grader_error"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--host", default="miryam")
    parser.add_argument("--key-file", type=Path)
    parser.add_argument("--reference", action="store_true", help="Check the grader with canonical solutions only")
    parser.add_argument("--cases", type=int, nargs="+", default=None)
    parser.add_argument("--all", action="store_true", help="Run all dataset tasks")
    parser.add_argument("--subset", choices=["pilot", "reserve", "slow"])
    parser.add_argument("--sample-device", help="ADB serial for optional between-case performance snapshots")
    parser.add_argument("--prompt-profile", choices=["server", "control", *PROMPTS], default="server",
                        help="Built-in prompt choice, overridden by --prompt-file")
    parser.add_argument("--prompt-file", type=Path,
                        help="System prompt text file. /dev/null sends no system prompt")
    parser.add_argument("--model", default="qwen4-coder",
                        help="Exact model ID advertised by the phone")
    parser.add_argument("--run-dir", type=Path, help="Persistent run directory, resumed if it exists")
    parser.add_argument("--dataset", type=Path, help="Cached HumanEval.jsonl.gz")
    parser.add_argument("--official-checkout", type=Path, help="Use the pinned official evaluator for each case")
    parser.add_argument("--port", type=int, default=18765)
    parser.add_argument("--effort", choices=["default", "omit", "off", "low", "high", "xhigh"], default="low")
    parser.add_argument("--max-tokens", type=int, default=0,
                        help="Reply cap; use 0 to omit the field and use the server default")
    parser.add_argument("--timeout", type=int, default=600, help="HTTP request timeout in seconds")
    args = parser.parse_args()
    official = None
    if args.official_checkout:
        checkout = str(args.official_checkout)
        rev = subprocess.check_output(["git", "-C", checkout, "rev-parse", "HEAD"], text=True).strip()
        clean = subprocess.run(["git", "-C", checkout, "diff", "--quiet", "HEAD", "--", "human_eval"]).returncode == 0
        if rev != OFFICIAL_REV or not clean:
            parser.error("official evaluator checkout has the wrong revision or modifications")
        official = (args.official_checkout / "human_eval/execution.py").read_text()
    if args.max_tokens < 0 or args.timeout < 1:
        parser.error("max-tokens must be nonnegative and timeout must be positive")
    if not args.reference and not args.key_file:
        parser.error("supply --key-file or --reference")
    raw = args.dataset.read_bytes() if args.dataset else urllib.request.urlopen(SOURCE, timeout=30).read()
    if hashlib.sha256(raw).hexdigest() != SHA256:
        parser.error("unexpected HumanEval dataset hash")
    tasks = {t["task_id"]: t for t in map(json.loads, gzip.decompress(raw).splitlines())}
    if sum(map(bool, (args.all, args.cases, args.subset))) > 1:
        parser.error("choose --all, --cases or --subset")
    if args.subset:
        args.cases = selected_cases(args.subset)
    if args.reference and args.prompt_profile != "server":
        parser.error("reference solutions do not use a system prompt")
    args.cases = sorted(int(k.split("/")[1]) for k in tasks) if args.all else (args.cases or [0, 1, 10, 57, 132])
    if len(set(args.cases)) != len(args.cases) or any(f"HumanEval/{i}" not in tasks for i in args.cases):
        parser.error("case IDs must be distinct and present in the dataset")
    cases = [tasks[f"HumanEval/{i}"] for i in args.cases]
    root = args.run_dir or Path(tempfile.mkdtemp(prefix="phone-humaneval-"))
    root.mkdir(parents=True, exist_ok=True)
    system_prompt = None if args.prompt_file is None else args.prompt_file.read_text()
    metadata = dict(model="reference" if args.reference else args.model, effort=args.effort,
                    cases=args.cases, dataset_sha256=SHA256)
    if args.prompt_profile != "server" or args.subset:
        metadata.update(prompt_profile=args.prompt_profile, subset=args.subset,
                        system_prompt=(system_prompt if args.prompt_file else PROMPTS.get(args.prompt_profile)), instruction=INSTRUCTION,
                        max_tokens=args.max_tokens or "server_default", timeout_seconds=args.timeout)
    if official is not None:
        metadata["evaluator"] = "openai/human-eval " + OFFICIAL_REV + " timeout=3s"
    if args.effort == "default" or args.max_tokens != 1536:
        metadata.update(max_tokens=args.max_tokens or "server_default", timeout_seconds=args.timeout)
        if not args.reference:
            model_list = phone_request(args.port, read_key(args.key_file))["data"]
            profiles = [item for item in model_list if item.get("id") == args.model]
            if len(profiles) != 1:
                parser.error(f"{args.model} is unavailable or ambiguous")
            metadata["advertised_profile"] = profiles[0]
            if args.effort == "default" and profiles[0].get("default_reasoning_effort") in (None, "off"):
                parser.error("server default does not advertise enabled reasoning")
    manifest = root / "run.json"
    if manifest.exists():
        if stable_metadata(json.loads(manifest.read_text())) != stable_metadata(metadata):
            parser.error("run directory belongs to a different benchmark")
    else:
        manifest.write_text(json.dumps(metadata, indent=2))
    prior = {}
    if (root / "results.jsonl").exists():
        for line in (root / "results.jsonl").read_text().splitlines():
            row = json.loads(line)
            prior[row["task"]] = row
    model = "reference" if args.reference else args.model
    print(root, model, flush=True)
    if not args.reference:
        key = read_key(args.key_file)
    passed = sum(row["status"] == "passed" for row in prior.values())
    for task in cases:
        if prior.get(task["task_id"], {}).get("status") in ("passed", "failed", "empty"):
            continue
        case = root / task["task_id"].split("/")[-1]
        case.mkdir(exist_ok=True)
        row = dict(task=task["task_id"], model=model, status="incomplete")
        saved = case / "generation.json"
        try:
            if args.reference:
                source = task["prompt"] + task["canonical_solution"]
            elif saved.exists():
                generation = json.loads(saved.read_text())
                row = generation["metrics"]
                source = generation["answer"]
            elif (case / "answer.txt").exists():
                raise ValueError("Untracked answer on disk. Review it before resuming.")
            else:
                if args.sample_device is not None:
                    row["device_before"] = phone_sample(args.sample_device)
                body = request_body(model, task["prompt"], args.effort, args.max_tokens,
                                    args.prompt_profile, system_prompt)
                (case / "request.json").write_text(json.dumps(body))
                print(f"\033[1;36m{task['task_id']} · {model}\033[0m", flush=True)
                prompt = body["messages"][-1]["content"].strip()
                if shutil.which("pygmentize"):
                    subprocess.run(["pygmentize", "-l", "python", "-f", "terminal256", "-O", "style=monokai"],
                                   input=prompt, text=True)
                else:
                    print(prompt, flush=True)
                start = time.monotonic()
                while True:
                    try:
                        data = phone_request(args.port, key, body, timeout=args.timeout)
                        break
                    except urllib.error.HTTPError as exc:
                        detail = exc.read().decode('utf-8', errors='replace')
                        with (case / 'http-errors.jsonl').open('a') as errors:
                            print(json.dumps(dict(status=exc.code, detail=detail, time=time.time())), file=errors)
                        if (exc.code != 503 or time.monotonic() - start + 60 >= args.timeout
                                or ("thermal_throttle" not in detail and "too hot" not in detail.lower())):
                            raise
                        print(f'HTTP 503: {detail}; retrying in 60 seconds', flush=True)
                        time.sleep(60)
                choice = data["choices"][0]
                row.update(seconds=round(time.monotonic() - start, 2), usage=data.get("usage"),
                           finish=choice.get("finish_reason"))
                source = choice["message"].get("content") or ""
                # Commit the sample before grading so a grader retry cannot resample.
                if args.sample_device is not None:
                    row["device_after"] = phone_sample(args.sample_device)
                pending = saved.with_suffix(".tmp")
                pending.write_text(json.dumps(dict(metrics=row, answer=source)))
                pending.replace(saved)
                reasoning = choice["message"].get("reasoning_content") or ""
                if reasoning:
                    (case / "reasoning.txt").write_text(reasoning)
                (case / "answer.txt").write_text(source)
            if not args.reference:
                block = re.fullmatch(r"\s*```(?:python|py)?\s*\n(.*?)\n```\s*", source, re.S | re.I)
                if block:
                    source = block[1]
            if source.strip():
                row["status"] = grade(args.host, task, source, case / "grade.log", official)
            else:
                row["status"] = "empty"
        except (OSError, subprocess.TimeoutExpired, ValueError, KeyError, IndexError) as exc:
            row.update(status="infrastructure_error", error=str(exc))
        with (root / "results.jsonl").open("a") as results:
            print(json.dumps(row), file=results)
        print(row, flush=True)
        passed += row["status"] == "passed"
        if row["status"] in ("grader_error", "infrastructure_error"):
            return 2
    print(f"{model} passed {passed}/{len(cases)} selected HumanEval cases")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
