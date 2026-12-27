"""Versioned two-file repairs. Only the starter tree and public results go to Hermes."""
import hashlib
import itertools
import json
from pathlib import Path
import subprocess
import sys
import tempfile

TASKS = {
    "storage": (
        "Fix cleanup(files, installed, pending) to return sorted unique unreferenced file IDs. "
        "Both maps contain variant -> list of IDs. A paused transfer owns its IDs.",
        {"owners.py": "def owners(installed, pending):\n    return set(installed)\n",
         "cleanup.py": "def cleanup(files, installed, pending):\n    return sorted(set(files) & owners(installed, pending))\n"},
        {"owners.py": "def owners(installed, pending):\n    return {x for rows in (installed, pending) for ids in rows.values() for x in ids}\n",
         "cleanup.py": "def cleanup(files, installed, pending):\n    return sorted(set(files) - owners(installed, pending))\n"}),
    "stream": (
        "Fix frames(chunks) to decode UTF-8 SSE lines beginning 'data: ' into payload strings. "
        "Chunks are lists of byte integers and may split a character. Ignore comments and [DONE]. "
        "Fix dispatch(chunks) to return unique payloads in first-seen order, including across replay.",
        {"frames.py": "def frames(chunks):\n    return [bytes(c).decode() for c in chunks]\n",
         "retry.py": "def dispatch(chunks):\n    return sorted(frames(chunks))\n"},
        {"frames.py": "def frames(chunks):\n    lines = b''.join(bytes(c) for c in chunks).decode().splitlines()\n    return [x[6:] for x in lines if x.startswith('data: ') and x[6:] != '[DONE]']\n",
         "retry.py": "def dispatch(chunks):\n    return list(dict.fromkeys(frames(chunks)))\n"}),
    "migration": (
        "Fix upgrade(text) to convert v1|name|value into v2|value|name and keep v2 as is. "
        "Require exactly three fields and a nonempty name, allow empty value. Raise ValueError on invalid records. "
        "Fix cli(rows, dry) to return validated original rows on dry run or upgraded rows otherwise.",
        {"format.py": "def upgrade(text):\n    return text.replace('v1', 'v2')\n",
         "cli.py": "def cli(rows, dry):\n    return [upgrade(row) for row in rows]\n"},
        {"format.py": "def upgrade(text):\n    v, a, b = text.split('|')\n    if v == 'v1' and a:\n        return 'v2|' + b + '|' + a\n    if v == 'v2' and b:\n        return text\n    raise ValueError()\n",
         "cli.py": "def cli(rows, dry):\n    result = [upgrade(row) for row in rows]\n    return rows if dry else result\n"}),
}


def cases(task, hidden):
    if task == "storage":
        for a, b, p in itertools.product([[], ["a"], ["b", "a"], ["c"]], repeat=3):
            args = [["c", "a", "d", "b", "d"], {"first": a, "second": b}, {"paused": p}]
            yield "cleanup", args, [k for k in "abcd" if k not in a + b + p]
            if not hidden and p:
                return
    elif task == "stream":
        values = ["z:猫", "a:é", "z:猫", "b:[]"] if hidden else ["b", "a", "b"]
        wire = list((": ping\r\n" + "".join("data: "+x+"\r\n\r\n" for x in values)
                     + "data: [DONE]\r\n\r\n").encode())
        for i in range(len(wire)+1) if hidden else [5]:
            args = [[wire[:i], wire[i:]]]
            yield "frames", args, values
            yield "dispatch", args, [values[0], values[1]] + values[3:]
    else:
        for key, val in [("a", "b"), ("猫", ""), ("x", "v1"), ("☀", " \t")]:
            v1, v2 = f"v1|{key}|{val}", f"v2|{val}|{key}"
            yield "upgrade", [v1], v2
            yield "cli", [[v1, v2], True], [v1, v2]
            yield "cli", [[v1, v2], False], [v2, v2]
            if not hidden:
                return
        for bad in ["x", "v3|x|y", "v1||z", "v2|z|", "v1|a|b|c"]:
            for dry in [True, False]:
                yield "cli", [["v1|ok|", bad], dry], {"error": "invalid"}


def digest(value):
    return hashlib.sha256(json.dumps(value, sort_keys=True).encode()).hexdigest()


def grade(task, files, hidden=False):
    rows = list(cases(task, hidden))
    data = {"files": files, "calls": [(n, args) for n, args, _ in rows]}
    with tempfile.TemporaryDirectory() as root:
        try:
            proc = subprocess.run([sys.executable, "-I", "-S", str(Path(__file__).with_name("worker.py").resolve())],
                                  cwd=root, env={}, input=json.dumps(data), text=True,
                                  capture_output=True, timeout=5, close_fds=True)
        except subprocess.TimeoutExpired:
            return "FAIL timeout"
    if proc.returncode:
        if proc.returncode < 0:
            return "FAIL resource limit"
        raise RuntimeError("Sandbox unavailable: " + proc.stderr[-250:])
    result = json.loads(proc.stdout)
    if "error" in result:
        return "FAIL " + result["error"]
    for (fn, args, expected), actual in zip(rows, result["values"], strict=True):
        if json.dumps(expected) != json.dumps(actual):
            return f"FAIL {fn} expected {expected!r}, got {actual!r}"[:300]
    return f"PASS {len(rows)}"


def selftest():
    for task, (_, broken, fixed) in TASKS.items():
        for hidden in [False, True]:
            assert grade(task, broken, hidden).startswith("FAIL")
            result = grade(task, fixed, hidden)
            assert result.startswith("PASS"), result
            print(task, "hidden" if hidden else "public", result)
    assert grade("storage", {"test.py": "import os"}).startswith("FAIL")
    assert grade("storage", {"test.py": "def cleanup(*a): return open('/etc/passwd')"}).startswith("FAIL")


if __name__ == "__main__":
    selftest()
