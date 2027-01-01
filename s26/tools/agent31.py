"""Run against LocalFrontier Server mode with the standard OpenAI Python SDK."""
import json
import os
from openai import OpenAI

def main():
    client=OpenAI(base_url=os.environ['LF_BASE_URL'],api_key=os.environ['LF_KEY'],
                  max_retries=0,timeout=180)
    model=client.models.list().data[0].id
    def chat(messages,stream=False,**kwargs):
        return client.chat.completions.create(model=model,messages=messages,
            stream=stream,max_tokens=256,**kwargs)
    def check(ok,what):
        if not ok:
            raise RuntimeError(what)
    prompt=[dict(role="user",content="Given status=201 retries=2, return retries. Digits only.")]
    for stream in (False,True):
        response=chat(prompt,stream)
        text=(''.join(x.choices[0].delta.content or '' for x in response if x.choices)
              if stream else response.choices[0].message.content)
        check(text.strip()=="2","Field extraction failed")
        print("Field extraction passed, streaming",stream)
    tools=[dict(type='function',function=dict(name='read_report',
        description='Return the test report. Takes no arguments.',
        parameters=dict(type='object',properties={},additionalProperties=False)))]
    for stream in (False,True):
        history=[dict(role='user',content='Use read_report and return only the failed count.')]
        response=chat(history,stream,tools=tools)
        if stream:
            parts=[c for x in response if x.choices for c in (x.choices[0].delta.tool_calls or [])]
            check(len(parts)==1,"Expected one buffered tool call")
            call=parts[0].model_dump(exclude={'index'},exclude_none=True)
        else:
            calls=response.choices[0].message.tool_calls or []
            check(len(calls)==1,"Model did not request the fixture")
            call=calls[0].model_dump(exclude_none=True)
        check(call['function']['name']=='read_report' and json.loads(call['function']['arguments'])=={},
              'Unexpected tool request')
        history += [dict(role='assistant',content=None,tool_calls=[call]),
                    dict(role='tool',tool_call_id=call['id'],content='tests=12 failed=3')]
        answer=chat(history,tools=tools).choices[0].message.content
        check(answer.strip()=='3','Incorrect tool result')
        print("Tool round trip passed, streaming",stream)

if __name__=='__main__':
    main()
