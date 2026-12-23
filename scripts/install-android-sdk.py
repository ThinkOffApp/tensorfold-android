#!/usr/local/bin/python3.12
"""Install Android SDK pieces under ~/Android/Sdk without sdkmanager (broken awk in some shims)."""
from __future__ import annotations

import hashlib
import io
import os
import shutil
import urllib.request
import zipfile
from pathlib import Path

BASE = "https://dl.google.com/android/repository"
SDK = Path(os.environ.get("ANDROID_HOME", Path.home() / "Android" / "Sdk"))
PACKAGES = (
    ("platform-tools", f"{BASE}/platform-tools_r37.0.4-linux.zip", None),
    ("platform-36", f"{BASE}/platform-36_r02.zip", SDK / "platforms"),
    ("build-tools-36", f"{BASE}/build-tools_r36_linux.zip", SDK / "build-tools"),
    ("ndk-27c", f"{BASE}/android-ndk-r27c-linux.zip", SDK / "ndk"),
)


def sha1(data: bytes) -> str:
    return hashlib.sha1(data).hexdigest()


def download(url: str) -> bytes:
    print(f"fetch {url}")
    with urllib.request.urlopen(url, timeout=600) as resp:
        return resp.read()


def unpack_zip(blob: bytes, dest: Path, relocate: str | None = None) -> None:
    dest.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(io.BytesIO(blob)) as zf:
        top = {n.split("/")[0] for n in zf.namelist() if n}
        tmp = dest / ".unpack-tmp"
        if tmp.exists():
            shutil.rmtree(tmp)
        tmp.mkdir(parents=True)
        zf.extractall(tmp)
        roots = [p for p in tmp.iterdir() if p.is_dir()]
        if len(roots) != 1:
            raise SystemExit(f"expected one top-level dir in zip, got {[p.name for p in roots]}")
        root = roots[0]
        if relocate:
            target = dest / relocate
            if target.exists():
                shutil.rmtree(target)
            shutil.move(str(root), str(target))
        else:
            for child in root.iterdir():
                t = dest / child.name
                if t.exists():
                    shutil.rmtree(t) if t.is_dir() else t.unlink()
                shutil.move(str(child), str(t))
        shutil.rmtree(tmp)


def main() -> None:
    SDK.mkdir(parents=True, exist_ok=True)
    for name, url, parent in PACKAGES:
        blob = download(url)
        print(f"{name}: {len(blob)} bytes sha1={sha1(blob)}")
        if name == "platform-tools":
            unpack_zip(blob, SDK / "platform-tools")
        elif name == "platform-36":
            unpack_zip(blob, parent, "android-36")
        elif name == "build-tools-36":
            unpack_zip(blob, parent, "36.0.0")
        elif name == "ndk-27c":
            unpack_zip(blob, parent, "27.2.12479018")
        else:
            raise SystemExit(name)
    print(f"SDK ready under {SDK}")
    for sub in ("platform-tools", "platforms/android-36", "build-tools/36.0.0", "ndk/27.2.12479018"):
        p = SDK / sub
        print(" ok" if p.exists() else " MISSING", sub)


if __name__ == "__main__":
    main()