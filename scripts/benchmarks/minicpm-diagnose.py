"""Capture an A57 tool-call response for diagnosis without credentials."""
import json
import os
from pathlib import Path
import time
from openai import OpenAI
from hermes_cli.model_switch import _load_direct_aliases, direct_alias_api_key
route = _load_direct_aliases()[os.environ.get("PHONE_ALIAS", "minicpm5-coder")]
out = Path(os.environ["PHONE_DIAG_DIR"])
out.mkdir(parents=True, exist_ok=True)
client = OpenAI(base_url=route.base_url, api_key=direct_alias_api_key(route), timeout=240, max_retries=0)
tool = dict(type="function", function=dict(name="lookup", description="Get the weather for a city",
    parameters=dict(type="object", properties=dict(city=dict(type="string")), required=["city"])))
for mode in ("auto", "required"):
    request = dict(model="minicpm5-15b", max_tokens=384, parallel_tool_calls=True,
        messages=[dict(role="system", content="Call tools when needed."),
                  dict(role="user", content="Use the lookup tool to get the weather for Paris and Rome.")],
        tools=[tool], tool_choice=mode)
    (out / (mode + "-request.json")).write_text(json.dumps(request, indent=2))
    print("Starting", mode, time.strftime("%H:%M:%S"), flush=True)
    try:
        result = client.chat.completions.create(**request)
        (out / (mode + "-response.json")).write_text(result.model_dump_json(indent=2))
        print(mode, "finish", result.choices[0].finish_reason, "response saved", flush=True)
    except Exception as error:
        (out / (mode + "-error.txt")).write_text(str(error))
        print(mode, type(error).__name__, str(error), flush=True)
