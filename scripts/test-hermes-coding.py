"""Exercise the actual Hermes turn loop against an ADB-forwarded Connect endpoint.

Use a disposable HERMES_HOME. The two tools operate only on a synthetic exercise.
No generated Python is executed.
"""
import argparse
import ast
import json
import os
import time
import urllib.request
from run_agent import AIAgent
from tools.registry import registry


def evaluate(node, values):
    if isinstance(node, ast.Name) and node.id in values:
        return values[node.id]
    if (isinstance(node, ast.Call) and isinstance(node.func, ast.Name)
            and node.func.id in ("min", "max") and len(node.args) == 2 and not node.keywords):
        left, right = (evaluate(item, values) for item in node.args)
        return (min if node.func.id == "min" else max)(left, right)
    raise ValueError("Use only x, lo, hi and binary min/max")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, required=True)
    parser.add_argument("--effort", default="off", choices=["off","low","high","xhigh"])
    args = parser.parse_args()
    base = f"http://127.0.0.1:{args.port}/v1"
    key = os.environ.pop("LF_CONNECT_KEY")
    req = urllib.request.Request(base + "/models", headers={"Authorization": "Bearer " + key})
    with urllib.request.urlopen(req, timeout=15) as response:
        model = json.load(response)["data"][0]["id"]
    start = time.monotonic()
    calls = []
    passed = False

    def read_case(*args, **kwargs):
        calls.append("read_case")
        print("read_case", flush=True)
        return "def clamp(x, lo, hi): return min(lo, max(hi, x))\nReturn x constrained to [lo, hi]. lo <= hi."

    def check_expression(data, **kwargs):
        nonlocal passed
        calls.append("check_expression")
        passed = False
        try:
            expr = data["expression"]
            print("candidate", ascii(expr)[:150], flush=True)
            if not isinstance(expr, str) or len(expr) > 128:
                return "Expected a short expression."
            if expr.strip().split(maxsplit=1)[:1] == ["return"]:
                return "Syntax error. Remove the leading return keyword and submit only the expression."
            tree = ast.parse(expr.strip(), mode="eval").body
            count = 0
            for lo in range(-10, 11):
                for hi in range(lo, 11):
                    for x in range(-20, 21):
                        got = evaluate(tree, dict(x=x, lo=lo, hi=hi))
                        expected = lo if x < lo else hi if x > hi else x
                        if got != expected:
                            return f"Failed for x={x}, lo={lo}, hi={hi}. Expected {expected}, got {got}."
                        count += 1
            passed = True
            print("check_expression", count, "passed", flush=True)
            return f"PASS {count} cases"
        except (SyntaxError, ValueError, KeyError, TypeError):
            return "Supply a Python expression using x, lo, hi and binary min/max."
    for fn, desc, props in [
        (read_case, "Read the broken Python function and specification.", {}),
        (check_expression, "Test just the corrected return expression.", {"expression": {"type": "string"}}),
    ]:
        registry.register(name=fn.__name__, toolset="lf_fixture", handler=fn,
                          schema={"name": fn.__name__, "description": desc, "parameters": {
                              "type": "object", "properties": props, "required": list(props)}})
    agent = AIAgent(provider="custom", base_url=base, api_key=key, model=model,
                    max_iterations=6, max_tokens=1024, enabled_toolsets=["lf_fixture"],
                    request_overrides={"extra_body": {"reasoning_effort": args.effort}},
                    quiet_mode=True, skip_context_files=True, skip_memory=True,
                    skip_background_review=True, run_budget_seconds=540)
    names = sorted(tool["function"]["name"] for tool in agent.tools)
    if names != ["check_expression", "read_case"]:
        raise RuntimeError(f"Unexpected tool set {names}")
    print(model, names, flush=True)
    result = agent.run_conversation(
        "Call read_case first. Fix the bug. Call check_expression with only the corrected "
        "Python return expression using binary min and max. When it passes report PASS and the count.")
    final = result.get("final_response") or ""
    ok = (calls[:1] == ["read_case"] and passed and "PASS" in final.upper()
          and "9471" in final.replace(",", ""))
    print(json.dumps(dict(calls=calls, graded=passed, ok=ok, final_chars=len(final),
                          seconds=round(time.monotonic()-start, 2))), flush=True)
    return 0 if ok else 1


if __name__ == "__main__":
    raise SystemExit(main())

