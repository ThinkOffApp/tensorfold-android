"""Run under Angel's Hermes Python. Report response channel counts without printing text."""
import os
from hermes_cli.config import load_config
from hermes_cli.model_switch import _load_direct_aliases, direct_alias_api_key
from hermes_constants import resolve_reasoning_config
from agent.transports.chat_completions import ChatCompletionsTransport
from agent.prompt_builder import PARALLEL_TOOL_CALL_GUIDANCE
from openai import OpenAI

alias = os.environ["PHONE_ALIAS"]
route = _load_direct_aliases()[alias]
tool = dict(type="function", function=dict(name="lookup", description="Look up one city",
            parameters=dict(type="object", properties=dict(city=dict(type="string")), required=["city"])))
body = ChatCompletionsTransport().build_kwargs(route.model, [
    dict(role="system",content=PARALLEL_TOOL_CALL_GUIDANCE),
    dict(role="user",content="Use lookup for Paris and Rome. Start with Paris.")],
    tools=[tool],base_url=route.base_url,reasoning_config=resolve_reasoning_config(load_config(), route.model))
assert body["parallel_tool_calls"] is False and PARALLEL_TOOL_CALL_GUIDANCE not in body["messages"][0]["content"]
body.update(stream=True,max_tokens=384)
print(alias,body.get("extra_body"),"parallel",body["parallel_tool_calls"],flush=True)
client=OpenAI(base_url=route.base_url,api_key=direct_alias_api_key(route),timeout=240,max_retries=0)
counts=dict(reasoning=0,answer=0)
calls=set()
for event in client.chat.completions.create(**body):
    for choice in event.choices:
        d=choice.delta
        counts["reasoning"]+=len(getattr(d,"reasoning_content",None) or "")
        counts["answer"]+=len(d.content or "")
        calls.update(t.index for t in d.tool_calls or [])
        if choice.finish_reason:
            print(choice.finish_reason,counts,"calls",len(calls),flush=True)
