"""Single fresh Hermes session for the multi-file repair suite."""
import argparse
import json
import os
from pathlib import Path
import tempfile
import time
import urllib.request

from fixtures import TASKS, digest, grade


def run(task, effort, port, deadline, iterations, tokens, max_total, output):
    from run_agent import AIAgent
    from tools.registry import registry

    base = f"http://127.0.0.1:{port}/v1"
    key = os.environ.pop("LF_CONNECT_KEY")
    req = urllib.request.Request(base + "/models", headers={"Authorization": "Bearer " + key})
    with urllib.request.urlopen(req, timeout=15) as response:
        model = json.load(response)["data"][0]["id"]
    if model not in ("qwen4-coder", "qwen4-chat", "qwen4-35b-a3b", "qwen4", "qwen4-listed"):
        raise RuntimeError("Select Qwen4")
    start = time.monotonic()
    spec, broken, _ = TASKS[task]
    events = []
    public_pass = set()
    with tempfile.TemporaryDirectory() as tmp:
        root = Path(tmp)
        for name, body in broken.items():
            (root / name).write_text(body)
        def snapshot():
            return {name: (root/name).read_text() for name in broken}

        def invoke(tool, data):
            files = snapshot()
            if tool == "read_sources":
                return json.dumps(files)
            if tool == "test_sources":
                result = grade(task, files)
                if result.startswith("PASS"):
                    public_pass.add(digest(files))
                return result
            name, body = data.get("path"), data.get("content")
            if name not in broken or not isinstance(body, str) or not 0 < len(body) <= 4096:
                return "Invalid file. Supply an existing path and full Python content (1..4096 characters)."
            (root/name).write_text(body)
            return "Saved " + name

        def handle(name):
            def call(data, **kwargs):
                t = time.monotonic()
                result = invoke(name, data)
                event = dict(tool=name, fields=sorted(data), size=len(json.dumps(data)),
                             at_ms=round((t-start)*1000), duration_ms=round((time.monotonic()-t)*1000),
                             result=result[:64] if name != "read_sources" else "read")
                events.append(event)
                print(json.dumps(event), flush=True)
                return result
            return call

        for name, desc, fields in [
                ("read_sources", "Read both Python files in the project.", []),
                ("patch_source", "Replace one file. Supply path and full Python content.", ["path","content"]),
                ("test_sources", "Run public tests against both current files.", [])]:
            registry.register(name=name, toolset="lf_fixture", handler=handle(name),
                              schema={"name":name,"description":desc,"parameters":{"type":"object",
                                      "properties":{k:{"type":"string"} for k in fields},"required":fields}})
        class BudgetAgent(AIAgent):
            def _max_tokens_param(self, value):
                remaining = max_total - int(getattr(self, "session_completion_tokens", 0) or 0)
                if remaining <= 0:
                    raise RuntimeError("Completion budget exhausted")
                return super()._max_tokens_param(min(value, remaining))

        agent = BudgetAgent(provider="custom", base_url=base, api_key=key, model=model,
                        max_iterations=iterations, max_tokens=tokens, enabled_toolsets=["lf_fixture"],
                        request_overrides={"extra_body":{"reasoning_effort":effort}},
                        quiet_mode=True, skip_context_files=True, skip_memory=True,
                        skip_background_review=True, run_budget_seconds=deadline)
        if sorted(t["function"]["name"] for t in agent.tools) != ["patch_source","read_sources","test_sources"]:
            raise RuntimeError(str([t["function"]["name"] for t in agent.tools]))
        prompt = (spec + " Read both files, correct both with patch_source, test_sources and fix failures. "
                  "They share a namespace. Use plain Python functions, no imports. Report PASS or FAIL with test count.")
        reply = agent.run_conversation(prompt).get("final_response") or ""
        files = snapshot()
        # The hidden grader receives a clean base plus the allowed changes only.
        patch = {k:v for k,v in files.items() if v != broken[k]}
        graded = grade(task, {**broken, **patch}, True)
        passed = graded.startswith("PASS")
        tested = digest(files) in public_pass
        result = dict(task=task, model=model, effort=effort, fixture_sha=digest(TASKS[task]),
                      prompt_sha=digest(prompt), patch_sha=digest(patch), changed=sorted(patch),
                      wall_ms=round(1000*(time.monotonic()-start)), events=events, grade=graded,
                      public_pass=tested, claimed_pass="PASS" in reply.upper(),
                      correct=passed and tested and any(e["tool"]=="read_sources" for e in events),
                      status="completed")
        output.write_text(json.dumps(result)+"\n")
        print(json.dumps({k:v for k,v in result.items() if k!="events"}))


if __name__ == "__main__":
    p = argparse.ArgumentParser()
    p.add_argument("task", choices=TASKS)
    p.add_argument("effort", choices=["high","xhigh"])
    p.add_argument("--port", type=int, required=True)
    p.add_argument("--deadline", type=int, default=3600)
    p.add_argument("--iterations", type=int, default=24)
    p.add_argument("--tokens", type=int, default=4096)
    p.add_argument("--max-total", type=int, default=24576)
    p.add_argument("--output", type=Path, required=True)
    run(**vars(p.parse_args()))
