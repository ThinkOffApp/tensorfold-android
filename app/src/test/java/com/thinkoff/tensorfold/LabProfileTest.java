package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.junit.Test;
import static org.junit.Assert.*;

public class LabProfileTest {
 @Test public void echoedQwenWrappersAreNotExtraCalls() throws Exception {
  String open="<tool_call>";
  String a=open+"\n<function=list_tools></function>\n</tool_call>";
  String b=a.replace("list_tools","list_servers");
  McpSettings.Selected suite=McpSettingsTest.suite(McpConfig.BUILTIN_SPEC,"list_servers","list_tools");
  for (String prefix : java.util.List.of(open,open+"\n\n"+open,open+open+open+open)) {
   String batch=prefix+a+b;
   AgentTools.Parsed parsed=AgentTools.parse(batch);
   assertEquals(2,parsed.calls.size());
   assertEquals(java.util.List.of(a.replace(">\n<function","><function"),b),
     ConnectTools.localFrames(batch,parsed,suite,new JSONArray(),2));
   assertNotNull(ConnectTools.localArguments(prefix+a,"list_tools","{}"));
   assertTrue(AgentTools.parse("Example: "+batch).calls.isEmpty());
   assertTrue(AgentTools.parse("~~~\n"+batch+"\n~~~").calls.isEmpty());
   assertNull(ConnectTools.localArguments(prefix+a+"</tool_call>","list_tools","{}"));
   assertNull(ConnectTools.localArguments(prefix+a+" commentary","list_tools","{}"));
  }
 }

 @Test public void qwenCommentaryBeforeMcpDiscoveryCallStillExecutes() {
  String reply="I'll start by discovering the Zword tools to get the exact schemas for `zword__find_function` and `zword__instructions_at`."
    +"<tool_call>\n<function=localfrontier__search_tools>\n<parameter=name>\nzword*\n</parameter>\n<parameter=examples>\ntrue\n</parameter>\n</function>\n</tool_call>";
  AgentTools.Parsed parsed=AgentTools.parse(reply);
  assertEquals(1,parsed.calls.size());
  assertEquals("localfrontier__search_tools",parsed.calls.get(0).name);
  assertEquals("zword*",parsed.calls.get(0).args.get("name"));
  assertEquals("true",parsed.calls.get(0).args.get("examples"));
 }

 @Test public void inlineCodeInCommentaryDoesNotSwallowFollowingToolCall() {
  String call="<tool_call>\n<function=localfrontier__search_tools>\n<parameter=name>\nzword*\n</parameter>\n</function>\n</tool_call>";
  assertEquals(1,AgentTools.parse("I need `zword__find_function` and `zword__instructions_at` first. "+call).calls.size());
  assertTrue(AgentTools.parse("Example: `"+call+"`").calls.isEmpty());
 }

 @Test public void completeStructuredResultsOrExplicitFailure() throws Exception {
  String body=new org.json.JSONObject().put("payload","📱".repeat(3500)).put("next_address","0x930").toString();
  assertEquals(body,ToolResult.forModel(ToolResult.transport(body),49152));
  for(String error: java.util.List.of(ToolResult.transport(body.repeat(20)),ToolResult.forModel(body,2048))){
   assertTrue(ToolResult.oversizedResult(error));
   assertTrue(new org.json.JSONObject(error).getBoolean("truncated"));
  }
 }

 @Test public void faultFields(){
  assertArrayEquals(new long[]{17,23},LabProfile.faults("123 (thread (name)) S 4 5 6 7 8 9 17 11 23 13"));
 }
 @Test public void timeCall(){
  AgentTools.Parsed parsed=AgentTools.parse(McpLab.sample);
  assertEquals(1,parsed.calls.size());
  assertEquals("UTC",parsed.calls.get(0).args.get("timezone"));
  assertEquals(0,AgentTools.parse("~~~\n"+McpLab.sample+"\n~~~").calls.size());
 }
 @Test public void thinkingNarrationIsNotAnExecutableCall(){
  String text="<think>I'll call list_tools, then search_tools for fetch, url and github.</think>";
  assertTrue(AgentTools.parse(text).calls.isEmpty());
 }
 @Test public void multipleActualCallsStayInOrder(){
  String batch=McpLab.sample+"\n"+McpLab.sample.replace("mcp_time","mcp_other");
  AgentTools.Parsed parsed=AgentTools.parse(batch);
  assertEquals(2,parsed.calls.size());
  assertEquals("mcp_time",parsed.calls.get(0).name);
  assertEquals("mcp_other",parsed.calls.get(1).name);
 }
 @Test public void discoveryBatchValidatesAllFramesBeforeDispatch() throws Exception {
  McpSettings.Selected suite=McpSettingsTest.suite(McpConfig.BUILTIN_SPEC,"list_servers","list_tools","write_file","read_file");
  String a="<tool_call><function=list_servers></function></tool_call>";
  String b="<function=list_tools></function>";
  String batch="<think>"+McpLab.sample+"</think>"+a+" "+b;
  AgentTools.Parsed parsed=AgentTools.parse(Thoughts.answerContent(batch));
  assertEquals(2,parsed.calls.size());
  assertTrue(AgentTools.parse("Example: "+a+" "+b).calls.isEmpty());
  JSONArray history=new JSONArray();
  assertEquals(java.util.List.of(a,b),ConnectTools.localFrames(batch,parsed,suite,history,2));
  assertEquals(0,history.length());
  assertNull(ConnectTools.localFrames(batch,parsed,suite,history,1));
  assertNull(ConnectTools.localFrames(batch+" extra",parsed,suite,history,2));
  assertEquals(2,ConnectTools.localFrames(a+a,AgentTools.parse(a+a),suite,history,2).size());
  String actions=b.replace("list_tools","read_file")+b.replace("list_tools","write_file");
  assertEquals(2,ConnectTools.localFrames(actions,AgentTools.parse(actions),suite,history,2).size());
  String mixed=a+b.replace("list_tools","write_file");
  assertNull(ConnectTools.localFrames(mixed,AgentTools.parse(mixed),suite,history,2));
 }
}
