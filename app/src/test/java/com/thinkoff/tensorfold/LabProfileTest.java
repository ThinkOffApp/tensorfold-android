package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.junit.Test;
import static org.junit.Assert.*;

public class LabProfileTest {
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
  assertNull(ConnectTools.localFrames(a+a,AgentTools.parse(a+a),suite,history,2));
  String actions=b.replace("list_tools","read_file")+b.replace("list_tools","write_file");
  assertEquals(2,ConnectTools.localFrames(actions,AgentTools.parse(actions),suite,history,2).size());
  String mixed=a+b.replace("list_tools","write_file");
  assertNull(ConnectTools.localFrames(mixed,AgentTools.parse(mixed),suite,history,2));
 }
}
