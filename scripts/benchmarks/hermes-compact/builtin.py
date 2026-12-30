"""Verify real Hermes read_file dispatch against a fresh, private nonce."""
import argparse
import json
import os
from pathlib import Path
import secrets
import sys
import tempfile
import time
from unittest.mock import patch

HERE = Path(__file__).resolve().parent


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--live", required=True, help="Trusted Connect URL including /v1")
    parser.add_argument("--deferred", action="store_true")
    args = parser.parse_args()
    key = os.environ.pop("LF_CONNECT_KEY")
    sys.path.insert(0, str(Path(os.environ.get("HERMES_SRC", "~/.hermes/hermes-agent")).expanduser().resolve()))
    os.umask(0o077)
    os.chdir(tempfile.mkdtemp(prefix="hermes-builtin-"))
    root = Path.cwd()
    print(root, flush=True)
    os.environ["HERMES_HOME"] = str(root)
    config = (HERE / "core-tools.yaml").read_text()
    if args.deferred:
        config += "    - read_file\n"
    Path("config.yaml").write_text(config)
    with patch("hermes_cli.venv_sync.prepare_launch", return_value=None):
        import hermes_bootstrap  # noqa: F401
    from hermes_constants import get_hermes_home
    from run_agent import AIAgent
    from tools.registry import registry
    from tools.toolsets import create_custom_toolset
    from openai.resources.chat.completions.completions import Completions
    if not Path(get_hermes_home()).samefile(root):
        raise RuntimeError("Hermes home was not isolated")
    create_custom_toolset("lf_read", "Read one test file", ["read_file"])
    target = root / "challenge.txt"
    nonce = secrets.token_hex(6)
    target.write_text(nonce + "\n")
    hits = []
    dispatch = registry.dispatch

    def scoped(name, data, **kwargs):
        if name == "read_file":
            if Path(data.get("path", "")).resolve() != target:
                return json.dumps({"error": "Only the challenge file is in scope"})
            result = dispatch(name, data, **kwargs)
            hits.append(nonce in str(result))
            print("read_file returned challenge", hits[-1], flush=True)
            return result
        if name not in ("tool_search", "tool_describe", "tool_call"):
            raise RuntimeError("Unexpected tool " + name)
        return dispatch(name, data, **kwargs)

    prompt = (HERE / "compact-coder.md").read_text().strip()
    expected = {"tool_search", "tool_describe", "tool_call"} if args.deferred else {"read_file"}
    send = Completions.create
    start = time.monotonic()

    def capture(client, **kwargs):
        body = {**kwargs, **(kwargs.get("extra_body") or {})}
        names = {t["function"]["name"] for t in body["tools"]}
        print(round(time.monotonic() - start, 2), sorted(names), flush=True)
        if (names != expected or body["messages"][0]["content"] != prompt
                or body.get("reasoning_effort") != "low"):
            raise RuntimeError("Unexpected tool set, prompt or effort")
        return send(client, **kwargs)

    with patch.object(registry, "dispatch", scoped), patch.object(Completions, "create", capture):
        agent = AIAgent(provider="custom", base_url=args.live, api_key=key, model="qwen4-coder",
                        enabled_toolsets=["lf_read"], max_iterations=7, max_tokens=1024,
                        request_overrides={"extra_body": {"reasoning_effort": "low"}},
                        quiet_mode=True, skip_context_files=True, skip_memory=True,
                        skip_background_review=True, run_budget_seconds=600)
        agent._cached_system_prompt = agent._cached_system_prompt_static = prompt
        agent._build_system_prompt = lambda *a, **kw: prompt
        result = agent.run_conversation(
            f"Read {target} with a file reading tool. Discover it if needed. "
            "Reply with only the file contents, without line numbers or formatting.")
    Path("result.json").write_text(json.dumps(result, default=str, indent=2))
    ok = any(hits) and (result.get("final_response") or "").strip() == nonce
    print("PASS" if ok else "FAIL", len(hits), "reads", round(time.monotonic() - start, 2), "s")
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
