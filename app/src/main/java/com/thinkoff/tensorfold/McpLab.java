package com.thinkoff.tensorfold;
import org.json.*;
final class McpLab {
 static final String TIME_SCHEMA="[{\"type\": \"function\", \"function\": {\"name\": \"mcp_time\", \"description\": \"Get current time in UTC\", \"parameters\": {\"type\": \"object\", \"properties\": {\"timezone\": {\"type\": \"string\"}}, \"required\": [\"timezone\"]}}}]";
 static final String sample="<tool_call>\n<function=mcp_time>\n<parameter=timezone>\nUTC\n</parameter>\n</function>\n</tool_call>";
 static JSONObject msg(String role,String text)throws Exception{return new JSONObject().put("role",role).put("content",text);}
 static void test(PhoneLab lab,boolean live)throws Exception{
  if(!live){try(LoopMcp fixture=new LoopMcp()){Remote r=new Remote(fixture.url,"fixture-only");Remote.Operation op=r.list().get(0);String text=r.invoke(op,"{\"timezone\":\"UTC\"}");PhoneLab.require(text.startsWith("UTC ")&&fixture.authenticated>=7,"Bearer transport");lab.log("Authenticated MCP requests="+fixture.authenticated);}}
  JSONArray history=new JSONArray("[{\"role\": \"system\", \"content\": \"First call mcp_time with timezone UTC. After the tool responds, return its UTC time as HH:mm:ss.\", \"lab_tools\": [{\"type\": \"function\", \"function\": {\"name\": \"mcp_time\", \"description\": \"Get current time in UTC\", \"parameters\": {\"type\": \"object\", \"properties\": {\"timezone\": {\"type\": \"string\"}}, \"required\": [\"timezone\"]}}}]}, {\"role\": \"user\", \"content\": \"What is the current UTC time? Use mcp_time.\"}]");
  String reply=live?lab.infer(history.toString()):sample;
  AgentTools.Parsed parsed=AgentTools.parse(reply);
  PhoneLab.require(parsed.calls.size()==1 && reply.replaceAll("\\s","").equals(sample.replaceAll("\\s","")),"Expected exactly one time call");
  AgentTools.Call call=parsed.calls.get(0);
  PhoneLab.require(call.name.equals("mcp_time")&&"UTC".equals(call.args.get("timezone")),"unexpected arguments");
  try(LoopMcp m=new LoopMcp()){
   try{
    String result=TimeProbe.run(m.url,call.args.get("timezone"));
    lab.log("MCP result "+result);
    PhoneLab.require(m.calls==1&&result.startsWith("UTC "),"unexpected response");
    if(live){
     history.put(msg("assistant","").put("tool_calls",new JSONArray().put(call.toJson()))).put(msg("tool",result));
     String answer=lab.infer(history.toString());
     PhoneLab.require(answer.contains(result.substring(15,23)),"time mismatch");
    }
   }finally{lab.log("MCP "+m.trace+" calls="+m.calls);}
  }
 }
}
