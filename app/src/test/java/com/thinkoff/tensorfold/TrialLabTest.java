package com.thinkoff.tensorfold;

import org.junit.Test;
import org.json.JSONArray;
import static org.junit.Assert.*;
import java.io.*;
import java.util.*;

public class TrialLabTest {
 @Test public void balanced(){
  Set<Integer> seen=new HashSet<>();
  for(int i=0;i<4;i++){
   assertEquals(TrialLab.BUDGETS[i],TrialLab.BUDGETS[7-i]);
   assertTrue(seen.add(TrialLab.BUDGETS[i]));
  }
  assertEquals(96,TrialLab.COUNT*TrialLab.BUDGETS.length);
  assertEquals(12,TrialLab.INPUT.length);
  for(int i=0;i<3;i++)assertEquals(TrialLab.INPUT[i],TrialLab.INPUT[i+9]);
 }
 @Test public void memory(){
  assertEquals(819,TrialLab.expectedSlots(768));
  assertEquals(1092,TrialLab.expectedSlots(1024));
  assertEquals(1638,TrialLab.expectedSlots(1536));
  assertEquals(2184,TrialLab.expectedSlots(2048));
  assertFalse(TrialLab.enoughMemory(2048,4000,216,false));
  assertTrue(TrialLab.enoughMemory(2048,4300,216,false));
  assertFalse(TrialLab.enoughMemory(2048,4300,216,true));
 }
 @Test public void thermal()throws Exception{
  String chat="[{\"role\":\"user\",\"content\":\"test\"}]";
  assertEquals(chat,TrialLab.adaptive(chat,2));
  for(int t=-1;t<=2;t++)for(String input:TrialLab.INPUT){
   int threshold=new int[]{17,18,16,14}[t+1];
   String json=TrialLab.adaptive(ChoiceLab.compact(input),t);
   assertTrue(json.startsWith("[{\"lab_choice\":true,"));
   JSONArray arr=new JSONArray(json);
   assertEquals(58,arr.getJSONObject(0).getInt("cut"));
   assertEquals(threshold,arr.getJSONObject(0).getInt("threshold"));
   assertEquals("Input:\n"+input,arr.getJSONObject(1).getString("content"));
  }
 }
 static ChoiceLab.Row row(int status,int n,boolean h)throws Exception{
  return new ChoiceLab.Row("LAB 0 1 0 mass=1 threshold="+TrialLab.cutoff(status)+" suffix="+n+
    " hmx="+(h?1:0)+" gpuForced="+(h?0:1)+" fallback=0 slots=1092 lru=0 pf=2 decay=98 hot=0 ahead=0 plain=0 reuse=58 savedChat=40");
 }
 @Test public void actualRoute()throws Exception{
  for(int t=0;t<=2;t++){
   int n=TrialLab.cutoff(t);
   TrialLab.verify(row(t,n-1,false),t,1024,false);
   TrialLab.verify(row(t,n,true),t,1024,false);
   try{TrialLab.verify(row(t,n,false),t,1024,false);fail();}catch(IOException expected){}
   try{TrialLab.verify(row(t,n,true),t,1536,false);fail();}catch(IOException expected){}
  }
 }
 @Test public void partial(){
  long[][] s=new long[8][];
  s[0]=new long[12];
  assertTrue(TrialLab.summary(s).contains("n=12"));
  assertTrue(TrialLab.summary(s).contains("2048 MiB  unavailable"));
 }
 @Test public void oldTruncationBoundary()throws Exception{
  for(int n:new int[]{127,128,129,255,256,257,7024,32768}){
   ByteArrayOutputStream buf=new ByteArrayOutputStream();
   byte[] keys=new byte[n*2];keys[n*2-1]=(byte)0xa7;
   LabProfile.frame(new DataOutputStream(buf),1,keys,n,1);
   assertEquals(16+keys.length,buf.size());
  }
 }
 @Test(expected=IOException.class) public void missingBytes()throws Exception{
  LabProfile.frame(null,1,new byte[256],256,0);
 }
 @Test(expected=IOException.class) public void badMissCount()throws Exception{
  LabProfile.frame(null,1,new byte[512],256,1);
 }
}
