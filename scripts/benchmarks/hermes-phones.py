"""Configure Angel's Hermes aliases using local key files. Run with Hermes' Python."""
import json
import os
from pathlib import Path
import re
import sys
import tempfile
import urllib.request
import yaml

os.umask(0o077)
home = Path(os.getenv("HERMES_HOME", Path.home()/".hermes"))
config, env = home/"config.yaml", home/".env"
original = config.read_text()
secrets = env.read_text()
aliases = {}
for name, ip, model, keyfile in [
    ("lfm3", "192.168.4.40", "lfm3-1.7b", sys.argv[1]),
    ("minicpm5", "192.168.4.20", "minicpm5-15b", sys.argv[2]),
]:
    url = f"http://{ip}:8765/v1"
    key = Path(keyfile).read_text().strip()
    if not re.fullmatch(r"[a-zA-Z0-9._=-]+", key):
        sys.exit("Invalid phone key")
    req = urllib.request.Request(url+"/models", headers={"Authorization":"Bearer "+key})
    with urllib.request.urlopen(req, timeout=10) as reply:
        if model not in [m["id"] for m in json.load(reply)["data"]]:
            sys.exit(f"Select {model} on {ip}")
    var = "LOCALFRONTIER_"+name.upper()+"_KEY"
    secrets = re.sub("^"+var+"=.*\n?", "", secrets, flags=re.M).rstrip()+"\n"+var+"="+key+"\n"
    for mode in ("chat", "coder"):
        aliases[name+"-"+mode] = dict(provider="custom", model=name+"-"+mode, base_url=url, key_env=var)
        print(name+"-"+mode, url, model)

s26 = next(p for p in yaml.safe_load(original)["custom_providers"]
           if p.get("name") == "LocalFrontier S26+")
for mode in ("chat", "coder"):
    alias = "qwen4-"+mode
    aliases[alias] = dict(provider="custom", model=alias, base_url=s26["base_url"], key_env=s26["key_env"])

start, end = "# BEGIN LocalFrontier phones", "# END LocalFrontier phones"
base = re.sub(re.escape(start)+".*?"+re.escape(end), "", original, flags=re.S).rstrip()
if "model_aliases" in yaml.safe_load(base):
    sys.exit("Existing model_aliases section requires manual merge")
if "model_overrides" in yaml.safe_load(base):
    sys.exit("Existing model_overrides requires manual merge")
limits = {k: dict(context_window=4096) for k in aliases if not k.startswith("qwen4-")}
updated = base+"\n"+start+"\n"+yaml.safe_dump({"model_aliases":aliases, "model_overrides":{"custom":limits}})+end+"\n"
assert yaml.safe_load(updated)["model_aliases"] == aliases
backup = Path(tempfile.mkdtemp(dir=home, prefix="before-phones-"))
for path, data in [(env, secrets), (config, updated)]:
    (backup/path.name).write_bytes(path.read_bytes())
    with tempfile.NamedTemporaryFile(mode="w", dir=home, delete=False) as tmp:
        tmp.write(data)
    os.replace(tmp.name, path)
print("Backup", backup)
