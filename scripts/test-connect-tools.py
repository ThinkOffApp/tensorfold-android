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


def check(base, key, model, multi=False):
    names = ["lookup_red", "lookup_blue"] if multi else ["get_test_code"]
    prompt = ("Call lookup_red and lookup_blue together in one response, once each, then return just "
              "the two codes separated by a space, red first. Plain text only. No Markdown or punctuation." if multi else
              "Call get_test_code once and reply with just the returned code.")
    tools = [dict(type="function", function=dict(name=name, description="Get the " + name[7:] + " code."
                  if multi else "Read the current test code.", parameters=dict(type="object", properties={})))
             for name in names]
    messages = [dict(role="user", content=prompt)]
    payload = dict(model=model, messages=messages, tools=tools, tool_choice="required",
                   parallel_tool_calls=multi, max_tokens=384, stream=True)
    if multi:
        payload["reasoning_effort"] = "off"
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
    if not done or finish != "tool_calls" or len(calls) != len(names):
        raise RuntimeError(f"Expected {len(names)} complete function calls")
    if len({call["id"] for call in calls}) != len(names):
        raise RuntimeError("Duplicate call IDs")
    values = {name: secrets.token_hex(4) for name in names}
    if {call["function"]["name"] for call in calls} != set(names):
        raise RuntimeError("Unexpected functions")
    messages.append(dict(role="assistant", content=None, tool_calls=calls))
    for index, call in enumerate(calls):
        if not call["id"] or call.pop("index") != index or json.loads(call["function"]["arguments"]) != {}:
            raise RuntimeError("Unexpected ID, index or arguments")
    for call in reversed(calls):
        messages.append(dict(role="tool", tool_call_id=call["id"], content=values[call["function"]["name"]]))
    nonce = " ".join(values.values())
    follow = dict(model=model, messages=messages, max_tokens=256, stream=False)
    if multi:
        follow["reasoning_effort"] = "off"
    with post(base, key, follow) as response:
        choice = json.load(response)["choices"][0]
    if choice["finish_reason"] != "stop" or choice["message"]["content"].strip() != nonce:
        raise RuntimeError(f"Expected exact fresh codes, finish={choice['finish_reason']}, "
                           f"answer length={len(choice['message'].get('content') or '')}")
    print("PASS. The model returned the exact code generated after the function call.")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("base", help="Trusted endpoint ending in /v1")
    parser.add_argument("model")
    parser.add_argument("--multi", action="store_true", help="Request two calls and return their results in reverse order")
    opts = parser.parse_args()
    check(opts.base, os.environ["OPENAI_API_KEY"], opts.model, opts.multi)
