"""Enable Server mode on a supported debug phone and save its private key locally."""
import os, sys, subprocess, time
import xml.etree.ElementTree as ET
from pathlib import Path

os.umask(0o077)
serial, destination = sys.argv[1:]
pkg = "com.thinkoff.tensorfold.lab"
def adb(*args, data=None):
    return subprocess.check_output(["adb", "-s", serial, *args], input=data)

prefs = "shared_prefs/server_mode.xml"
def read():
    return ET.fromstring(adb("shell", "-T", "run-as", pkg, "sh", "-c",
        "'if test -f shared_prefs/server_mode.xml; then cat shared_prefs/server_mode.xml; else echo \"<map/>\"; fi'"))

root = read()
if root.find("boolean[@name='on'][@value='true']") is None:
    adb("shell", "am", "force-stop", pkg)
    root = read()
    flag = root.find("boolean[@name='on']")
    if flag is None:
        flag = ET.SubElement(root, "boolean", name="on")
    flag.set("value", "true")
    adb("shell", "-T", "run-as", pkg, "sh", "-c",
        "'cat > shared_prefs/server_mode.xml.new && mv shared_prefs/server_mode.xml.new shared_prefs/server_mode.xml'",
        data=ET.tostring(root))
adb("shell", "monkey", "-p", pkg, "1")
for attempt in range(15):
    time.sleep(1)
    key = read().findtext("string[@name='key']")
    if key:
        with Path(destination).open("x") as out:
            print(key, file=out)
        break
else:
    sys.exit("Server key unavailable")
