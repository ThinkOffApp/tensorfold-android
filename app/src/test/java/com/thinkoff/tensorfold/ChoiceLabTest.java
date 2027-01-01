package com.thinkoff.tensorfold;

import org.junit.Test;
import org.json.JSONArray;
import static org.junit.Assert.*;

public class ChoiceLabTest {
 @Test public void timings(){
  long[] samples={33,4,9,2,18};
  assertEquals(9,ChoiceLab.percentile(samples,50));
  assertEquals(33,ChoiceLab.percentile(samples,95));
  assertEquals(33,samples[0]);
 }
 @Test public void reliability()throws Exception{
  ChoiceLab.Row v1=new ChoiceLab.Row("LAB 0.0495665 0.8588200 0.0916134 mass=0.0005179 bounded=0 depth=0 tokens=100 reuse=0");
  assertEquals(1,v1.winner);
  assertFalse(v1.ok(0));
  ChoiceLab.Row valid=new ChoiceLab.Row("LAB 0.35 0.55 0.10 mass=1.0000000 bounded=0 depth=1 tokens=100 reuse=58");
  assertTrue(valid.ok(0));
  assertEquals(58,ChoiceLab.field(valid.raw,"reuse"));
 }
 @Test public void labPrefixAndReplay()throws Exception{
  String s=ChoiceLab.prompt(0,58,false,false);
  assertTrue(s.startsWith("[{\"lab_choice\":true,"));
  assertEquals(58,new JSONArray(s).getJSONObject(0).getInt("cut"));
  assertEquals(-32,new JSONArray(ChoiceLab.prompt(1,-32,true,true)).getJSONObject(0).getInt("cut"));
  assertTrue(new JSONArray(s).getJSONObject(1).getString("content").contains("parcel"));
 }
}
