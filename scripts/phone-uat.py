"""Drive a single lab phone through accessibility. No screenshots or saved grants."""
import argparse
import hashlib
import json
import re
import shlex
import subprocess
import xml.etree.ElementTree as ET
from pathlib import Path

APP = "com.thinkoff.tensorfold.lab"
ACTIVITY = APP + "/com.thinkoff.tensorfold.ChatActivity"
APKS = Path(__file__).resolve().parents[1] / "app/build/outputs/apk"


def adb(*args):
    return subprocess.check_output(["adb", "-s", serial, *args], timeout=120).decode().strip()


def shell(*args):
    return adb("shell", shlex.join(args))


def install():
    for package, apk in [(APP, APKS / "github/debug/app-github-debug.apk"),
                         (APP + ".test", APKS / "androidTest/github/debug/app-github-debug-androidTest.apk")]:
        digest = hashlib.sha256(apk.read_bytes()).hexdigest()
        print(adb("install", "-r", str(apk)))
        path = shell("pm", "path", package).splitlines()[0].removeprefix("package:")
        if shell("sha256sum", path).split()[0] != digest:
            raise SystemExit("Installed APK differs from " + apk.name)
        print(package, digest)


def history(count):
    def read(path):
        return adb("exec-out", "run-as", APP, "cat", "files/" + path)
    chat = read("current.txt")
    if not chat.isdecimal():
        raise SystemExit("No active saved chat")
    data = json.loads(read("chats/" + chat + ".json"))
    print(chat, data.get("workspace", {}).get("cwd", ""))
    for msg in data["history"][-count:]:
        role, content = msg["role"], msg.get("content") or ""
        if role == "system":
            continue
        if role == "tool":
            try:
                result = json.loads(content)
            except ValueError:
                result = None
            if isinstance(result, dict) and "exit_code" in result:
                print(role, len(content), result["exit_code"], "truncated" if result.get("truncated") else "",
                      "stderr", repr(result.get("stderr", "")[:360]))
                continue
        if msg.get("tool_calls"):
            print(role, str(msg["tool_calls"])[:480])
        else:
            print(role, len(content), content[:480])


def screen():
    data = adb("exec-out", "uiautomator", "dump", "/dev/tty")
    if "</hierarchy>" not in data:
        raise SystemExit("No idle accessibility window. Retry after generation settles.")
    tree = ET.fromstring(data.split("</hierarchy>")[0] + "</hierarchy>")
    return [n.attrib for n in tree.iter("node") if n.get("package") == APP]


def label(node):
    return node["content-desc"] or node["text"]


def click(nodes, name):
    matches = [n for n in nodes if label(n).casefold() == name.casefold()
               and n["enabled"] == "true" and n["clickable"] == "true"]
    if len(matches) != 1:
        raise SystemExit("Expected one enabled target for " + name)
    x, y, right, bottom = map(int, re.findall(r"\d+", matches[0]["bounds"]))
    shell("input", "tap", str((x + right)//2), str((y + bottom)//2))


def review(nodes, decision, expected):
    cards = [n["text"] for n in nodes if n["text"].startswith("NewTermux · ")]
    if len(cards) != 1:
        if decision:
            raise SystemExit("No unique project approval card")
        for n in nodes:
            if label(n).startswith(("Generation status:", "Effort,", "Model:", "Allow ", "Deny ")):
                print(label(n))
        return
    fingerprint = hashlib.sha256(cards[0].encode()).hexdigest()[:16]
    if not decision:
        print(fingerprint, cards[0])
        return
    if fingerprint != expected:
        raise SystemExit("Request changed. Review again.")
    click(nodes, decision + " once")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial")
    sub = parser.add_subparsers(dest="action", required=True)
    for action in ("install", "status", "start"):
        sub.add_parser(action)
    for action in ("send", "allow", "deny", "tap"):
        sub.add_parser(action).add_argument("value", help="prompt, reviewed card fingerprint or label")
    sub.add_parser("history").add_argument("count", type=int, nargs="?", default=6)
    args = parser.parse_args()
    serial = args.serial
    if args.action == "history":
        history(args.count)
    elif args.action == "install":
        install()
    elif args.action == "start":
        shell("input", "keyevent", "KEYCODE_WAKEUP")
        shell("wm", "dismiss-keyguard")
        shell("cmd", "statusbar", "collapse")
        print(shell("am", "start", "-W", "-n", ACTIVITY))
    elif args.action == "send":
        print(shell("am", "start", "-n", ACTIVITY, "-a", "android.intent.action.SEND",
                    "-t", "text/plain", "--ez", "do_submit", "true",
                    "--es", "android.intent.extra.TEXT", args.value))
    elif args.action == "tap":
        if args.value.casefold() in ("allow once", "deny once"):
            parser.error("Use allow or deny with the reviewed fingerprint")
        click(screen(), args.value)
    else:
        review(screen(), None if args.action == "status" else args.action, getattr(args, "value", None))
