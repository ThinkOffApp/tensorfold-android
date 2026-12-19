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
   seen.add(TrialLab.BUDGETS[i]);
  }
  assertEquals(3,seen.size());
  assertEquals(512,TrialLab.COUNT*TrialLab.BUDGETS.length);
  for(int b=0;b<8;b++){
   boolean[][] byCase=new boolean[8][8],byPosition=new boolean[8][8],pairs=new boolean[8][8];
   for(int j=0;j<64;j++){
    int id=TrialLab.caseId(b,j),v=TrialLab.mode(b,j);
    assertEquals(v,TrialLab.mode(7-b,63-j));
    assertEquals(id,TrialLab.caseId(7-b,63-j));
    assertFalse(byCase[id][v]);byCase[id][v]=true;
    assertFalse(byPosition[j%8][v]);byPosition[j%8][v]=true;
    if(j%8!=0){
     int prev=TrialLab.mode(b,j-1);
     assertFalse(pairs[prev][v]);pairs[prev][v]=true;
    }
   }
  }
 }
 @Test public void variants()throws Exception{
  for(int id=0;id<8;id++)for(int v=0;v<8;v++){
   JSONArray arr=new JSONArray(TrialLab.adaptive(TrialLab.request(id,v),0));
   assertEquals(TrialLab.effective(id,v),arr.getJSONObject(0).getInt("variant"));
   assertEquals(58,arr.getJSONObject(0).getInt("cut"));
   assertEquals("Input:\n"+TrialLab.INPUT[id],arr.getJSONObject(1).getString("content"));
   ChoiceLab.Row r=new ChoiceLab.Row("LAB 0 1 0 mass=1 direct="+(v&1)+" suffix=9 pad="+(v&1)+
    " merged="+(v&2)+" overlap="+(v&4)+" depth=0 replay=0");
   assertTrue(TrialLab.exercised(r,v));
   assertFalse(TrialLab.exercised(r,v^2));
  }
 }
 @Test public void regression()throws Exception{
  assertFalse(TrialLab.within(.0010165,.0162428));
  assertTrue(TrialLab.within(.01,.01));
  assertEquals(6,TrialLab.effective(7,7));
  assertEquals(7,TrialLab.effective(6,7));
  assertEquals(240,new JSONArray(TrialLab.adaptive(TrialLab.request(7,5),2)).getJSONObject(0).getInt("threshold"));
  long[][] s=new long[8][];
  s[0]=new long[64];s[0][7]=-1;s[0][0]=9999;
  assertTrue(TrialLab.summary(s).contains("0.0 → 0.0 (n=7 each)"));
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
  s[0]=new long[64];
  assertTrue(TrialLab.summary(s).contains("n=8 each"));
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
