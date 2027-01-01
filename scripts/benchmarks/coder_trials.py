"""Frozen prompt variants and diagnostic subsets. Selection never changes with new outcomes."""
import json
import re
import subprocess
from pathlib import Path
from statistics import median


CODER = "You are Qwen4, a coding assistant. Complete the requested work."
REPORT = "Report changes and verification clearly."
CHECK = ("Before returning code, briefly check your implementation against the supplied examples "
         "and one edge case. Check syntax, imports, function calls and loop termination. "
         "Correct any mistakes before answering. Follow the requested output format.")
PROMPTS = {"coder": f"{CODER} {REPORT}", "review": f"{CODER} {CHECK} {REPORT}"}


HIGH = "20261230T224534Z-coder-default"


def ledger(stem):
    root = Path(__file__).resolve().parents[2] / "docs/benchmarks"
    rows = json.loads((root / f"s26-humaneval-{stem}.json").read_text())["results"]
    return {int(row["task"].split("/")[1]): row for row in rows}


def selected_cases(subset):
    off = ledger("2026-12-30")
    high = ledger(HIGH)
    cases = {"pilot": [], "reserve": [], "slow": []}
    for i in range(164):
        seconds = high[i]["seconds"]
        if seconds > 600:
            cases["slow"].append(i)
        elif "failed" in (off[i]["status"], high[i]["status"]):
            cases["pilot" if seconds < 90 else "reserve"].append(i)
    return cases[subset]


def phone_sample(serial):
    """Take one snapshot between cases. Never count ADB time as inference time."""
    cmd = ("dumpsys battery | grep temperature; dumpsys thermalservice | grep 'Thermal Status:'; "
           "dumpsys cpuinfo | grep '/com.thinkoff.tensorfold.lab:' | head -1")
    try:
        data = subprocess.check_output(["adb", "-s", serial, "shell", cmd], text=True,
                                       timeout=15, stderr=subprocess.STDOUT)
    except (subprocess.SubprocessError, OSError) as exc:
        return {"error": str(exc)}
    result = {}
    for field, pattern, divisor in [
        ("battery_c", r"temperature:\s*(-?\d+)", 10),
        ("thermal", r"Thermal Status:\s*(\d+)", 1),
        ("app_cpu_pct", r"([\d.]+)%\s+\d+/com\.thinkoff\.tensorfold\.lab:", 1),
    ]:
        match = re.search(pattern, data)
        result[field] = float(match[1]) / divisor if match else None
    return result


def summary(root):
    manifest = json.loads((root / "run.json").read_text())
    ids = selected_cases(manifest["subset"])
    rows = {int(r["task"].split("/")[1]): r for r in
            map(json.loads, (root / "results.jsonl").read_text().splitlines())}
    if (manifest["cases"] != ids or set(rows) != set(ids)
            or any(r["status"] not in ("passed", "failed", "empty") for r in rows.values())):
        raise ValueError("Incomplete diagnostic group")
    old = ledger(HIGH)
    def rate(results):
        return median(results[i]["usage"]["completion_tokens"] / results[i]["seconds"] for i in ids)
    def correct(results):
        return {i for i in ids if results[i]["status"] == "passed"}
    current, prior = correct(rows), correct(old)
    return dict(subset=manifest["subset"], profile=manifest["prompt_profile"],
                cases=len(ids), passed=len(current), previous_high_passed=len(prior),
                gained=sorted(current-prior), lost=sorted(prior-current),
                median_seconds=median(r["seconds"] for r in rows.values()),
                request_seconds=round(sum(r["seconds"] for r in rows.values()), 2),
                median_effective_tokens_per_second=round(rate(rows), 3),
                previous_high_rate=round(rate(old), 3),
                check_slowdown=rate(rows) < 0.90 * rate(old))


if __name__ == "__main__":
    import sys
    print(json.dumps(summary(Path(sys.argv[1])), indent=2))
