"""Exercise a live Qwen4 Connect endpoint without executing model-generated code."""
import argparse
import json
import os
import secrets
import urllib.request


def post(base, key, payload):
    request = urllib.request.Request(
        base.rstrip("/") + "/chat/completions",
        data=json.dumps(payload).encode(),
        headers={"Content-Type": "application/json", "Authorization": "Bearer " + key},
    )
    return urllib.request.build_opener(urllib.request.ProxyHandler({}), NoRedirect()).open(request, timeout=180)


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def check(base, key, model):
    fn = dict(name="get_test_code", description="Read the current test code.",
              parameters=dict(type="object", properties={}))
    messages = [dict(role="user", content="Call get_test_code once and reply with just the returned code.")]
    payload = dict(model=model, messages=messages, tools=[dict(type="function", function=fn)],
                   tool_choice="required", max_tokens=384, stream=True)
    ticks, calls, finish, done = 0, [], None, False
    with post(base, key, payload) as response:
        for line in response:
            if line.startswith(b":"):
                ticks += 1
            if not line.startswith(b"data: "):
                continue
            if line.strip() == b"data: [DONE]":
                done = True
                break
            data = json.loads(line[6:])
            if "error" in data:
                raise RuntimeError(data["error"])
            choice = data["choices"][0]
            calls.extend(choice["delta"].get("tool_calls", []))
            finish = choice.get("finish_reason") or finish
    print("Heartbeats", ticks, "finish", finish, "calls", len(calls), flush=True)
    if not done or finish != "tool_calls" or len(calls) != 1:
        raise RuntimeError("Expected one complete function call")
    call = calls[0]
    if (call.pop("index") != 0 or call["function"]["name"] != fn["name"]
            or json.loads(call["function"]["arguments"]) != {}):
        raise RuntimeError("Unexpected function or arguments")
    nonce = secrets.token_hex(4)
    messages.extend([dict(role="assistant", content=None, tool_calls=[call]),
                     dict(role="tool", tool_call_id=call["id"], content=nonce)])
    with post(base, key, dict(model=model, messages=messages, max_tokens=256, stream=False)) as response:
        choice = json.load(response)["choices"][0]
    if choice["finish_reason"] != "stop" or choice["message"]["content"].strip() != nonce:
        raise RuntimeError("Expected exactly the fresh code in the answer")
    print("PASS. The model returned the exact code generated after the function call.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", help="Trusted endpoint ending in /v1")
    parser.add_argument("model")
    opts = parser.parse_args()
    check(opts.base, os.environ["OPENAI_API_KEY"], opts.model)
