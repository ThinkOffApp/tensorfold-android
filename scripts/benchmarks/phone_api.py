#!/usr/bin/env python3
"""Check the forwarded phone API and show request counts without prompts or credentials."""
import argparse
import json
from pathlib import Path
import re
import shlex
import subprocess
import urllib.request


def read_key(path):
    key = Path(path).read_text().strip()
    if not key or "\n" in key:
        raise ValueError("key file must contain a single nonempty key")
    return key


def phone_request(port, key, body=None, timeout=None):
    endpoint = "models" if body is None else "chat/completions"
    request = urllib.request.Request(
        f"http://127.0.0.1:{port}/v1/{endpoint}",
        data=None if body is None else json.dumps(body).encode(),
        headers={"Authorization": "Bearer " + key, "Content-Type": "application/json"})
    with urllib.request.urlopen(request, timeout=timeout if timeout is not None else (10 if body is None else 600)) as response:
        return json.load(response)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=18765)
    parser.add_argument("--key-file", help="Also check authentication and list model limits")
    parser.add_argument("--apk", action="store_true", help="Hash the installed base APK")
    parser.add_argument("--package", default="com.thinkoff.tensorfold.lab")
    args = parser.parse_args()
    if not re.fullmatch(r"[a-zA-Z0-9_.]+", args.package):
        parser.error("invalid Android package")
    forwards = subprocess.check_output(["adb", "forward", "--list"], text=True)
    devices = [serial for serial, local, remote in map(str.split, forwards.strip().splitlines())
               if local == f"tcp:{args.port}" and remote == "tcp:8765"]
    if len(devices) != 1:
        parser.error(f"expected one ADB forward from tcp:{args.port} to tcp:8765")

    def shell(command):
        return subprocess.check_output(["adb", "-s", devices[0], "shell", command],
                                       text=True, timeout=45).strip()

    print(devices[0], shell("getprop ro.product.model"), args.package)
    version = shell(f"dumpsys package {args.package} | grep -E 'versionCode=|versionName=' | head -2")
    if not version:
        parser.error("no installed package version found")
    print(" ".join(version.split()))
    if args.apk:
        path = shell(f"pm path --user 0 {args.package} | head -1 | cut -d: -f2")
        print("APK SHA-256", shell("sha256sum " + shlex.quote(path)).split()[0])
    battery = shell("dumpsys battery | grep -E '^ +level:|^ +temperature:'")
    values = dict(re.findall(r"(level|temperature):\s*(-?\d+)", battery))
    if "level" in values and "temperature" in values:
        print(f"Battery {values['level']}%, {int(values['temperature']) / 10:.1f} °C")
    if args.key_file:
        for model in phone_request(args.port, read_key(args.key_file))["data"]:
            print({k: model.get(k) for k in ("id", "context_length", "max_output_tokens",
                                             "default_reasoning_effort")})
    logs = shell("logcat -d -v time -s TFConnect | tail -50")
    for line in logs.splitlines():
        event = re.search(r"(?:request from server 127\.0\.0\.1, \d+ messages, max \d+ tokens"
                          r"|answered server 127\.0\.0\.1, \d+ pieces, \w+)$", line)
        if event:
            print(line[:18], event.group())


if __name__ == "__main__":
    main()
