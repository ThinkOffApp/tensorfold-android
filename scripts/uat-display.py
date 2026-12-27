"""Keep an unlocked Android test display awake, including on battery power."""
import re
import subprocess
import sys
import time


def shell(*args):
    return subprocess.check_output(["adb", "-s", serial, "shell", *args],
                                   text=True, timeout=10).strip()


def check():
    power = shell("dumpsys", "power")
    window = shell("dumpsys", "window", "policy")
    if "mWakefulness=Awake" not in power or re.search(r"^\s*showing=true$", window, re.M):
        raise RuntimeError(f"{serial} asleep or locked")
    return next((line for line in power.splitlines() if line.startswith("lastUserActivityTime=")), "")


if __name__ == "__main__":
    serial, stop_file = sys.argv[1:]
    from pathlib import Path
    stop = Path(stop_file)
    interval = max(1, min(90, int(shell("settings", "get", "system", "screen_off_timeout")) / 3000))
    started = time.monotonic()
    while not stop.exists():
        print(f"{serial} +{time.monotonic()-started:.0f}s awake, unlocked {check()}", flush=True)
        shell("input", "keyevent", "KEYCODE_UNKNOWN")
        deadline = time.monotonic() + interval
        while not stop.exists() and time.monotonic() < deadline:
            time.sleep(1)
    print(f"{serial} final awake, unlocked {check()}", flush=True)
