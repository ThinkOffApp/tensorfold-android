"""Isolated Hermes discovery test with scripted replies or a live Connect server."""
import argparse
import ast
import json
import os
from pathlib import Path
import runpy
import sys
import tempfile
import time
from unittest.mock import patch
from urllib.request import Request, urlopen

HERE = Path(__file__).resolve().parent
SCRIPT = [
    ("read_case", {}),
    ("tool_search", {"queries": ["test expression"]}),
    ("tool_describe", {"names": ["check_expression"]}),
    ("tool_call", {"calls": [{"name": "check_expression",
                              "arguments": {"expression": "max(lo,min(hi,x))"}}]}),
]


def scripted_reply(index, stream):
    from openai.types.chat import ChatCompletion, ChatCompletionChunk
    meta = dict(id="trial", created=int(time.time()), model="qwen4-coder")
    message = dict(role="assistant", content="PASS 9471 cases")
    finish = "stop"
    if index < len(SCRIPT):
        name, args = SCRIPT[index]
        call = dict(id=f"call{index}", type="function",
                    function=dict(name=name, arguments=json.dumps(args)))
        if stream:
            call["index"] = 0
        message.update(content=None, tool_calls=[call])
        finish = "tool_calls"
    if stream:
        def chunk(delta, reason=None):
            return ChatCompletionChunk(**meta, object="chat.completion.chunk",
                                       choices=[dict(index=0, delta=delta, finish_reason=reason)])
        return iter([chunk(message), chunk({}, finish)])
    return ChatCompletion(**meta, object="chat.completion",
                          choices=[dict(index=0, message=message, finish_reason=finish)])


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--live", metavar="BASE_URL", help="Connect API URL including /v1")
    options = parser.parse_args()
    key = "fixture"
    if options.live:
        key = os.environ.pop("LF_CONNECT_KEY")
        req = Request(options.live.rstrip("/") + "/models", headers={"Authorization": "Bearer " + key})
        with urlopen(req, timeout=10) as response:
            if not any(m["id"] == "qwen4-coder" for m in json.load(response)["data"]):
                raise RuntimeError("qwen4-coder unavailable")

    src = Path(os.environ.get("HERMES_SRC", "~/.hermes/hermes-agent")).expanduser().resolve()
    sys.path.insert(0, str(src))
    os.umask(0o077)
    os.chdir(tempfile.mkdtemp(prefix="hermes-compact-"))
    os.environ["HERMES_HOME"] = str(Path.cwd())
    print("live" if options.live else "scripted model", Path.cwd())
    Path("config.yaml").write_text((HERE / "core-tools.yaml").read_text() + "    - check_expression\n")
    # Use the installed environment without provisioning dependencies for a temporary home.
    with patch("hermes_cli.venv_sync.prepare_launch", return_value=None):
        import hermes_bootstrap  # noqa: F401
    from hermes_constants import get_hermes_home
    if not Path(get_hermes_home()).samefile(Path.cwd()):
        raise RuntimeError("Hermes home was not isolated")
    from run_agent import AIAgent
    from tools.registry import registry
    from tools import deferral
    from openai.resources.chat.completions.completions import Completions

    evaluate = runpy.run_path(str(HERE.parents[1] / "test-hermes-coding.py"))["evaluate"]
    calls = []
    start = time.monotonic()

    def read_case(*args, **kwargs):
        calls.append("read_case")
        return "def clamp(x, lo, hi): return min(lo, max(hi, x))\nConstrain x to [lo, hi]. lo <= hi."

    def check_expression(data, **kwargs):
        calls.append("check_expression")
        expr = data["expression"]
        if not isinstance(expr, str) or len(expr) > 128:
            return "Expected a short expression"
        try:
            node = ast.parse(expr, mode="eval").body
            count = 0
            for lo in range(-10, 11):
                for hi in range(lo, 11):
                    for x in range(-20, 21):
                        if evaluate(node, dict(x=x, lo=lo, hi=hi)) != min(hi, max(x, lo)):
                            return "Failed"
                        count += 1
        except (SyntaxError, ValueError):
            return "Use x, lo, hi and binary min/max"
        calls.append("passed")
        return f"PASS {count} cases"

    for fn, desc, props in [
        (read_case, "Read the broken Python function and specification.", {}),
        (check_expression, "Test the corrected return expression against all cases.",
         {"expression": {"type": "string"}}),
    ]:
        registry.register(name=fn.__name__, toolset="lf_fixture", handler=fn, schema=dict(
            name=fn.__name__, description=desc,
            parameters=dict(type="object", properties=props, required=list(props))))

    prompt = (HERE / "compact-coder.md").read_text().strip()
    send = Completions.create
    requests = []

    def capture(client, **kwargs):
        index = len(requests)
        body = {k: v for k, v in kwargs.items() if k in
                ("messages", "tools", "model", "reasoning_effort", "stream", "max_tokens")}
        body.update(kwargs.get("extra_body") or {})
        Path(f"request-{index}.json").write_text(json.dumps(body, indent=2, default=str))
        names = [t["function"]["name"] for t in body["tools"]]
        print(round(time.monotonic() - start, 2), index, names, flush=True)
        if (body.get("reasoning_effort") != "low" or body["messages"][0]["content"] != prompt
                or set(names) != {"read_case", "tool_search", "tool_describe", "tool_call"}):
            raise RuntimeError("Unexpected prompt, effort or tool set")
        requests.append(index)
        if options.live:
            return send(client, **kwargs)
        return scripted_reply(index, kwargs.get("stream"))

    core = deferral._core_tool_names() | {"read_case"}
    with patch.object(deferral, "_core_tool_names", return_value=core), \
            patch.object(Completions, "create", capture):
        agent = AIAgent(provider="custom", base_url=options.live or "http://127.0.0.1:1/v1",
                        api_key=key, model="qwen4-coder", max_iterations=8, max_tokens=1024,
                        enabled_toolsets=["lf_fixture"], quiet_mode=True, skip_context_files=True,
                        skip_memory=True, skip_background_review=True, run_budget_seconds=900,
                        request_overrides={"extra_body": {"reasoning_effort": "low"}})
        agent._cached_system_prompt = agent._cached_system_prompt_static = prompt
        agent._build_system_prompt = lambda *args, **kwargs: prompt
        result = agent.run_conversation(
            "Call read_case. Fix the bug. Discover the tool that tests a corrected return "
            "expression and use it with only the Python expression using binary min and max. "
            "Report PASS and the exact case count if verified.")
    Path("result.json").write_text(json.dumps(result, default=str, indent=2))
    final = result.get("final_response") or ""
    print(calls, final[:300], round(time.monotonic() - start, 2))
    ok = (requests and calls[:1] == ["read_case"] and "passed" in calls
          and "PASS" in final.upper() and "9471" in final.replace(",", ""))
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())
