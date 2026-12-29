"""Collect paired smoke measurements or six graded repair attempts over ADB."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import runpy
import subprocess
import sys
import tempfile
import time
import urllib.request
import uuid
import xml.etree.ElementTree as ET
from fixtures import TASKS, digest, selftest

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]


def output(*cmd):
    return subprocess.check_output(cmd, text=True, timeout=25).strip()


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument("serial")
    p.add_argument("--package", default="com.thinkoff.tensorfold.lab")
    p.add_argument("--output", type=Path, required=True)
    p.add_argument("--revision", required=True)
    p.add_argument("--arm", choices=["A","B"], default="A")
    p.add_argument("--mode", choices=["smoke","tools","repairs"], default="repairs")
    p.add_argument("--task", choices=TASKS)
    p.add_argument("--effort", choices=["high","xhigh"])
    p.add_argument("--deadline", type=int, default=3600)
    p.add_argument("--iterations", type=int, default=24)
    p.add_argument("--tokens", type=int, default=4096)
    p.add_argument("--max-total", type=int, default=24576)
    p.add_argument("--pairs", type=int, default=1)
    args = p.parse_args()
    if min(args.deadline,args.iterations,args.tokens,args.max_total,args.pairs)<1:
        p.error("Limits must be positive")
    if args.mode=="repairs":
        selftest()
    folder = args.output.resolve()
    folder.mkdir(mode=0o700, parents=True, exist_ok=True)
    adb = ["adb","-s",args.serial]
    def shell(*cmd):
        return output(*adb,"shell",*cmd)
    private = ["run-as",args.package]
    pref = ET.fromstring(shell(*private,"cat","shared_prefs/server_mode.xml"))
    key = pref.find("string[@name='key']").text
    app = shell("pm","path",args.package).splitlines()[0].removeprefix("package:")
    apk = shell("sha256sum",app).split()[0]
    abi = shell("dumpsys","package",args.package)
    native = re.search(r"nativeLibraryDir=([^\s]+)",abi)
    # Some package managers only expose legacyNativeLibraryDir, the parent of the ABI folder.
    # This install channel packages and extracts arm64-v8a exclusively.
    library_dir = native[1] if native else str(Path(app).parent / "lib/arm64")
    lib = shell("sha256sum", library_dir + "/libtensorfold_vulkan.so").split()[0]
    if not re.fullmatch("[a-f0-9]{64}", lib):
        raise RuntimeError("Could not identify the installed Vulkan library")
    build = output("git","-C",ROOT,"rev-parse",args.revision)
    pin = json.loads(output("git","-C",ROOT,"show",build+":engine-pin.json"))["commit"]
    harness = digest({p.name:p.read_text() for p in HERE.glob("*.py")})
    boot = shell("cat","/proc/sys/kernel/random/boot_id")
    def severity():
        m = re.search(r"Thermal Status:\s*(\d+)",shell("dumpsys","thermalservice"))
        return int(m[1]) if m else None
    def engine():
        return shell(*private,"tail","-n","500","cache/engine-stderr.log").splitlines()
    port = output(*adb,"forward","tcp:0","tcp:8765")
    base = "http://127.0.0.1:"+port+"/v1"
    def request(path, data=None):
        req = urllib.request.Request(base+path, data=None if data is None else json.dumps(data).encode(),
              headers={"Authorization":"Bearer "+key,"Content-Type":"application/json"})
        return urllib.request.urlopen(req, timeout=180)
    try:
        with request("/models") as response:
            model = json.load(response)["data"][0]["id"]
        if model not in ("qwen4-coder", "qwen4-chat", "qwen4-35b-a3b", "qwen4","qwen4-listed"):
            raise RuntimeError("Select Qwen4")
        runs = [(t,e) for t in ([args.task] if args.task else TASKS)
                for e in ([args.effort] if args.effort else ("high","xhigh"))]
        if args.mode in ("smoke", "tools"):
            runs = [(args.mode, "off")]
        for pair in range(args.pairs):
            for task, effort in runs:
                row = dict(schema=1,run_id=uuid.uuid4().hex,task=task,effort=effort,model=model,
                           pair=pair,arm=args.arm,app_rev=build,engine_rev=pin,apk_sha=apk,
                           so_sha=lib,harness_sha=harness,deadline=args.deadline,tokens=args.tokens,
                           max_total=args.max_total,iterations=args.iterations,status="infra_error")
                def save():
                    with (folder/"attempts.jsonl").open("a") as f:
                        f.write(json.dumps(row)+"\n")
                    print(row["run_id"],task,effort,row["status"],row.get("grade"),flush=True)
                row["start_thermal"] = severity()
                if (row["start_thermal"] or 0) >= 3 or shell("cat","/proc/sys/kernel/random/boot_id") != boot:
                    row.update(status="blocked")
                    save()
                    return 2
                before = engine()
                start=time.monotonic()
                try:
                    if task == "tools":
                        # Reuse the standalone probe without handing the key to a shell or argv.
                        probe = HERE.parent / "test-connect-tools.py"
                        row["probe_sha"] = digest(probe.read_text())
                        runpy.run_path(str(probe))["check"](base, key, model, multi=True)
                        row.update(status="completed", correct=True)
                    elif task=="smoke":
                        prompt="Return only the string ORANGE."
                        row["prompt_sha"]=digest(prompt)
                        body = dict(model=model, messages=[dict(role="user",content=prompt)],
                                    stream=True,max_tokens=32,reasoning_effort="off")
                        reply=""
                        with request("/chat/completions",body) as response:
                            for line in response:
                                if line.strip()==b"data: [DONE]":
                                    break
                                if line.startswith(b"data: "):
                                    choice=json.loads(line[6:])["choices"][0]
                                    value=choice["delta"].get("content") or ""
                                    if value and not reply:
                                        row["ttft_ms"]=round(1000*(time.monotonic()-start))
                                    reply+=value
                                    row["finish_reason"]=choice.get("finish_reason")
                            else:
                                raise RuntimeError("Truncated stream")
                        row.update(status="completed", correct=reply.strip()=="ORANGE")
                    else:
                        with tempfile.TemporaryDirectory() as d:
                            home=Path(d)
                            (home/"config.yaml").write_text('tools:\n  tool_search:\n    enabled: "off"\n')
                            target=home/"result.json"
                            env={k:os.environ[k] for k in ("PATH","PYTHONPATH","LANG","LD_LIBRARY_PATH") if k in os.environ}
                            env.update(HERMES_HOME=d,HOME=d,LF_CONNECT_KEY=key)
                            with (folder/(row["run_id"]+".log")).open("w") as log:
                                subprocess.run([sys.executable,HERE/"repair.py",task,effort,"--port",port,
                                    "--deadline",str(args.deadline),"--iterations",str(args.iterations),
                                    "--tokens",str(args.tokens),"--max-total",str(args.max_total),"--output",target],
                                    cwd=d,env=env,timeout=args.deadline+30,stdout=log,stderr=subprocess.STDOUT,check=True)
                            row.update(json.loads(target.read_text()))
                except subprocess.TimeoutExpired:
                    row["status"]="timeout"
                finally:
                    row.setdefault("wall_ms",round(1000*(time.monotonic()-start)))
                    try:
                        row["end_thermal"]=severity()
                        tail=engine()
                        overlap=next(n for n in range(min(len(tail),len(before)),-1,-1)
                                     if not n or before[-n:]==tail[:n])
                        row["native"]=[dict(re.findall(r"(\w+)=([\d./]+)",line))
                                    for line in tail[overlap:] if line.startswith(("VK_CHAT_DONE ","VK_CHAT_PROFILE "))]
                    finally:
                        save()
    finally:
        subprocess.run([*adb,"forward","--remove","tcp:"+port],check=True)


if __name__=="__main__":
    sys.exit(main())
