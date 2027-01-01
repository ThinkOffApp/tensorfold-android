"""Run the Android Vulkan chat CLI against installed weights, preserving raw output."""
import argparse
import json
import re
import shlex
import subprocess
import time
from pathlib import Path

PROMPTS = [
    ("What is the capital of Finland? Reply with only the city name.", "Helsinki"),
    ("Reply with exactly the word orange.", "orange"),
    ("What is 17 plus 25? Reply with just the number.", "42"),
]
MODELS = ["lfm3-1.7b", "minicpm5-2b"]
ROOT = Path(__file__).resolve().parents[1]


def shell(*args, timeout=20):
    return subprocess.run(["adb", "-s", options.serial, "shell", shlex.join(args)],
                          capture_output=True, text=True, timeout=timeout, errors="replace")


def telemetry():
    result = {}
    for key, cmd, pattern in [
        ("battery_deciC", ["dumpsys", "battery"], r"temperature: (\d+)"),
        ("thermal", ["dumpsys", "thermalservice"], r"Thermal Status: (\d+)"),
        ("available_kib", ["cat", "/proc/meminfo"], r"MemAvailable:\s+(\d+)"),
    ]:
        match = re.search(pattern, shell(*cmd).stdout)
        result[key] = int(match[1]) if match else None
    return result


def benchmark(model):
    folder = "/sdcard/Android/data/com.thinkoff.tensorfold.lab/files/" + model
    manifest = json.loads((ROOT / f"app/src/main/assets/{model}.manifest.json").read_text())
    for f in manifest["files"]:
        if shell("stat", "-c", "%s", folder + "/" + f["path"]).stdout.strip() != str(f["size"]):
            raise SystemExit(f"{model} missing or incomplete: {f['path']}")
    for index, (prompt, expected) in enumerate(PROMPTS):
        # Alternate which path goes first to reduce filesystem cache bias.
        for mode in (("pgo", "plain") if index % 2 == 0 else ("plain", "pgo")):
            start = telemetry()
            if start["thermal"] is None or start["thermal"] >= 3:
                raise SystemExit(f"Check thermal status: {start}")
            args = ["env", "TF_VK_DENSE_MAX_CTX=4096", "TF_VK_CHAT_MAX_TOKENS=48",
                    "TF_VK_PRINT_IDS=1", "TF_VK_DISABLE_PREFIX_REUSE=1"]
            args.extend([options.cli, mode, folder, json.dumps([{"role":"user","content":prompt}])])
            t = time.monotonic()
            run = shell(*args, timeout=240)
            elapsed = round(time.monotonic()-t, 3)
            metrics = dict(re.findall(r"(\w+)=([0-9.]+)\b", run.stderr))
            rate = re.search(r"\(([0-9.]+) tok/s\)", run.stderr)
            answer = run.stdout.split("</think>")[-1].strip()
            row = dict(serial=options.serial, model=model, revision=manifest["revision"],
                       mode=mode, prompt=prompt, expected=expected, output=run.stdout,
                       exact=answer.casefold()==expected.casefold(), exit=run.returncode,
                       wall_seconds=elapsed, before=start, after=telemetry(), metrics=metrics,
                       decode_tps=float(rate[1]) if rate else None, log=run.stderr)
            with options.output.open("a") as out:
                print(json.dumps(row), file=out)
            print(model, mode, expected, row["exact"], row["decode_tps"], answer[:70], flush=True)
            if run.returncode or not rate:
                raise SystemExit(run.stderr[-500:])


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial")
    parser.add_argument("output", type=Path)
    parser.add_argument("models", nargs="+", choices=MODELS)
    parser.add_argument("--cli", default="/data/local/tmp/lf-uat35/small-model-probe")
    options = parser.parse_args()
    for name in options.models:
        benchmark(name)
