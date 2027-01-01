"""Install the Angel phone adapter for Hermes d8778557."""
import os, sys, tempfile, shutil
from pathlib import Path
import yaml

os.umask(0o077)
home = Path.home()/".hermes"
agent = home/"hermes-agent/agent"
helper = '''
def localfrontier_request(kwargs, base_url, config):
    """Translate only Angel's three LocalFrontier endpoints."""
    url = (base_url or "").rstrip("/")
    binary = url in ("http://192.168.4.40:8765/v1", "http://192.168.4.20:8765/v1")
    if not binary and url != "http://192.168.4.26:8765/v1":
        return kwargs
    alias = kwargs.get("model", "")
    if not binary and alias == "qwen4-coder":
        selected = _localfrontier_model(url)
        if selected:
            kwargs["model"] = selected
            binary = selected not in ("qwen4-chat", "qwen4-coder")
    if alias in ("lfm3-coder","lfm3-chat","minicpm5-coder","minicpm5-chat"):
        kwargs["model"] = "lfm3-1.7b" if alias.startswith("lfm3-") else "minicpm5-15b"
    extra = dict(kwargs.get("extra_body") or {})
    level = kwargs.pop("reasoning_effort", None) or extra.pop("reasoning_effort", None)
    extra.pop("reasoning_effort", None)
    nested = extra.pop("reasoning", None)
    cfg = config or nested or {}
    if isinstance(cfg, dict):
        level = "off" if cfg.get("enabled") is False else cfg.get("effort", level)
    if binary and alias in ("lfm3-coder", "minicpm5-coder") and kwargs.get("tools"):
        messages = list(kwargs.get("messages", []))
        rule = "Inspect relevant code first, preserve user edits, and verify changes. Report failures."
        if messages and messages[0].get("role") in ("system", "developer") and isinstance(messages[0].get("content"), str):
            messages[0] = dict(messages[0], content=messages[0]["content"].rstrip() + chr(10) + rule)
        else:
            messages.insert(0, dict(role="system", content=rule))
        kwargs["messages"] = messages
    if binary:
        if level and alias != "qwen4-coder":
            extra["enable_thinking"] = level not in ("none", "off")
    elif level:
        if level == "none":
            level = "off"
        if level not in ("off", "low", "high", "xhigh"):
            raise ValueError("Qwen4 accepts off, low, high or xhigh")
        extra["reasoning_effort"] = level
    if extra:
        kwargs["extra_body"] = extra
    else:
        kwargs.pop("extra_body", None)
    return kwargs


def _localfrontier_model(url):
    """Follow the selected S26+ model at request time, including tool follow-ups."""
    import os
    import requests
    from dotenv import dotenv_values
    from hermes_cli.config import load_config_readonly
    from hermes_constants import get_hermes_home

    providers = load_config_readonly().get("custom_providers") or []
    route = next((p for p in providers if isinstance(p, dict)
                  and str(p.get("base_url", "")).rstrip("/") == url), None)
    if not route or not route.get("key_env"):
        return None  # Isolated clients may supply their own endpoint credentials.
    name = route["key_env"]
    key = os.environ.get(name) or dotenv_values(get_hermes_home() / ".env").get(name)
    if not key:
        raise ValueError("Missing LocalFrontier discovery credential for " + name)
    with requests.Session() as session:
        session.trust_env = False
        response = session.get(url + "/models", headers={"Authorization": "Bearer " + key},
                               timeout=(3, 5), allow_redirects=False)
        response.raise_for_status()
        if response.status_code != 200:
            raise ValueError("Unexpected LocalFrontier discovery response")
        return _localfrontier_select(response.json()["data"])


def _localfrontier_select(models):
    ids = {entry["id"] for entry in models if isinstance(entry.get("id"), str) and entry["id"]}
    for preferred in ("qwen4-coder", "qwen4-chat"):
        if preferred in ids:
            return preferred
    if len(ids) == 1:
        return ids.pop()
    raise ValueError("Select one model in LocalFrontier or choose an explicit Hermes model.")
'''
files = {
    agent/"reasoning_effort.py": ("", helper),
    agent/"transports/chat_completions.py": ('    return api_kwargs\n\n\n# Mistral', '''    from agent.reasoning_effort import localfrontier_request
    return localfrontier_request(api_kwargs, params.get("base_url"), params.get("reasoning_config"))


# Mistral'''),
    agent/"auxiliary_client.py": ('    return merge_session_affinity_headers(kwargs, provider, base_url, _runtime_main_value("session_id") or None)', '''    from agent.reasoning_effort import localfrontier_request
    localfrontier_request(kwargs, effective_base, reasoning_config)
    return merge_session_affinity_headers(kwargs, provider, base_url, _runtime_main_value("session_id") or None)'''),
}
changes = {}
for path,(old,new) in files.items():
    src = path.read_text()
    if new in src:
        continue
    if old and src.count(old)!=1:
        sys.exit("Inspect updated Hermes source before installing: "+str(path))
    if not old and "\ndef localfrontier_request(" in src:
        if not src.rstrip().endswith("    return kwargs"):
            sys.exit("Inspect existing adapter before upgrading")
        src = src[:src.index("\ndef localfrontier_request(")]
    changes[path] = src.replace(old,new) if old else src+new
    compile(changes[path],str(path),"exec")
config = home/"config.yaml"
src = config.read_text()
if "reasoning_overrides" not in yaml.safe_load(src)["agent"]:
    changes[config] = src.replace("\nagent:\n", """\nagent:
  reasoning_overrides:
    lfm3-chat: false
    lfm3-coder: false
    minicpm5-chat: false
    minicpm5-coder: false
    qwen4-coder: low
    qwen4-chat: high
""",1)
    assert yaml.safe_load(changes[config])["agent"]["reasoning_overrides"]
elif "    lfm3-1.7b: false" in src:
    changes[config] = src.replace("    lfm3-1.7b: false", "    lfm3-chat: false\n    lfm3-coder: false").replace("    minicpm5-15b: false","    minicpm5-chat: false\n    minicpm5-coder: false")
if changes:
    backup = Path(tempfile.mkdtemp(dir=home,prefix="before-reasoning-"))
    print("Backup",backup)
    for path,data in changes.items():
        shutil.copy2(path,backup/path.name)
        with tempfile.NamedTemporaryFile(mode="w",dir=path.parent,delete=False) as f:
            f.write(data)
        os.replace(f.name,path)
