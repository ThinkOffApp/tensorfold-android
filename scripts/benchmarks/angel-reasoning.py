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
    if alias in ("lfm3-coder","lfm3-chat","minicpm5-coder","minicpm5-chat"):
        kwargs["model"] = "lfm3-1.7b" if alias.startswith("lfm3-") else "minicpm5-15b"
    extra = dict(kwargs.get("extra_body") or {})
    level = kwargs.pop("reasoning_effort", None) or extra.pop("reasoning_effort", None)
    extra.pop("reasoning_effort", None)
    nested = extra.pop("reasoning", None)
    cfg = config or nested or {}
    if isinstance(cfg, dict):
        level = "off" if cfg.get("enabled") is False else cfg.get("effort", level)
    if kwargs.get("tools"):
        from agent.prompt_builder import PARALLEL_TOOL_CALL_GUIDANCE
        kwargs["parallel_tool_calls"] = False
        extra.pop("parallel_tool_calls", None)
        messages = list(kwargs.get("messages", []))
        for i, msg in enumerate(messages):
            if msg.get("role") not in ("system", "developer") or not isinstance(msg.get("content"), str):
                continue
            content = msg["content"].replace(PARALLEL_TOOL_CALL_GUIDANCE, "")
            content = content.replace("- Batch independent lookups: when several reads/searches don't depend on each other, issue them together in one turn instead of one at a time.", "")
            messages[i] = dict(msg, content=content)
        rule = "Call at most one tool per turn. Wait for its result before calling another."
        if messages and messages[0].get("role") in ("system", "developer") and isinstance(messages[0].get("content"), str):
            messages[0] = dict(messages[0], content=messages[0]["content"].rstrip() + chr(10) + rule)
        else:
            messages.insert(0, dict(role="system", content=rule))
        if binary and alias.endswith("-coder"):
            messages[0]["content"] += chr(10) + "Inspect relevant code first, preserve user edits, and verify changes. Report failures."
        kwargs["messages"] = messages
    if binary:
        if level:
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
