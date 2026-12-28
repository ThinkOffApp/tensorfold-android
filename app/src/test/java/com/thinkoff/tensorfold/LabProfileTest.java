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
 @Test public void multipleActualCallsAreKeptAsABatchForExplicitRejection(){
  String batch=McpLab.sample+"\n"+McpLab.sample.replace("mcp_time","mcp_other");
  AgentTools.Parsed parsed=AgentTools.parse(batch);
  assertEquals(2,parsed.calls.size());
  assertEquals("mcp_time",parsed.calls.get(0).name);
  assertEquals("mcp_other",parsed.calls.get(1).name);
 }
}
