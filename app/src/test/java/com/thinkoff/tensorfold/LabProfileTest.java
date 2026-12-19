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
}
