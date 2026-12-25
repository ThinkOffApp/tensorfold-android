package com.thinkoff.tensorfold;

import org.junit.Test;
import org.json.JSONArray;
import static org.junit.Assert.*;
import java.io.*;
import java.util.*;

public class TrialLabTest {
 @Test public void balanced(){
  int count=0;
  for(int b=0;b<18;b++){
   boolean[] seen=new boolean[16];
   int first=0;
   if(b<16)assertEquals(1,TrialLab.CREDIT[b]+TrialLab.CREDIT[b^1]);
   if(TrialLab.CREDIT[b]==1)count++;
   assertArrayEquals(TrialLab.ORDER[b],TrialLab.ORDER[b^1]);
   for(int k=0;k<16;k++){
    int id=TrialLab.ORDER[b][k];
    assertFalse(seen[id]);seen[id]=true;
    assertEquals(k/8,id/8);
    first+=TrialLab.arm(b,k,0);
    assertEquals(1,TrialLab.arm(b,k,0)+TrialLab.arm(b,k,1));
   }
   assertEquals(8,first);
  }
  assertEquals(8,count);
 }
 @Test public void variants()throws Exception{
  for(int id=0;id<16;id++)for(int arm=0;arm<2;arm++){
   int v=TrialLab.mode(id,arm);
   String raw=TrialLab.request(id,v,1,false,false);
   checkJsonObject(raw,id,v);
   assertEquals(arm==1 && TrialLab.LENGTH[id]<=18,v==7);
   for(int t=-1;t<=2;t++)
    assertEquals(new int[]{17,18,16,14}[t+1],new JSONArray(TrialLab.adaptive(raw,t)).getJSONObject(0).getInt("threshold"));
  }
  String diag=TrialLab.adaptive(TrialLab.request(7,1,0,true,true),0);
  assertEquals(240,new JSONArray(diag).getJSONObject(0).getInt("threshold"));
  assertTrue(new JSONArray(diag).getJSONObject(0).getBoolean("layerProbe"));
 }
 static void checkJsonObject(String raw,int id,int v)throws Exception{
  JSONArray a=new JSONArray(raw);
  assertEquals(v,a.getJSONObject(0).getInt("variant"));
  assertEquals(id<8?58:75,a.getJSONObject(0).getInt("cut"));
  assertTrue(a.getJSONObject(0).getBoolean("uniqueCredit"));
  assertEquals("Input:\n"+(id<8?TrialLab.INPUT[id]:RouteCases.INPUT[id-8]),a.getJSONObject(1).getString("content"));
 }
 static ChoiceLab.Row row(int suffix,int hmx,int cut)throws Exception{
  return new ChoiceLab.Row("LAB 1 0 0 mass=1 threshold=18 suffix="+suffix+" hmx="+hmx+
    " gpuForced="+(1-hmx)+" fallback=0 slots=2184 lru=0 pf=2 decay=98 uniqueCredit=0 hot=0 ahead=0 plain=0 reuse="+cut+" savedChat=40");
 }
 @Test public void checkActualDispatch()throws Exception{
  TrialLab.verify(row(18,1,58),0,2048,6,0,false);
  TrialLab.verify(row(17,0,75),0,2048,9,0,false);
  try{TrialLab.verify(row(18,0,58),0,2048,6,0,false);fail();}catch(IOException expected){}
 }
 @Test public void checkPolicyAndState()throws Exception{
  ChoiceLab.Row r=row(17,0,75);
  try{TrialLab.verify(r,0,2048,9,1,false);fail();}catch(IOException expected){}
  try{TrialLab.verify(r,0,2048,6,0,false);fail();}catch(IOException expected){}
  try{TrialLab.verify(r,0,1024,9,0,false);fail();}catch(IOException expected){}
 }
 @Test public void activated()throws Exception{
  ChoiceLab.Row r=new ChoiceLab.Row("LAB 1 0 0 mass=1 direct=1 pad=1 suffix=17 merged=4 overlap=39 depth=0 replay=0");
  assertTrue(TrialLab.exercised(r,7));
  assertFalse(TrialLab.exercised(r,6));
  assertFalse(TrialLab.exercised(r,3));
  assertFalse(TrialLab.exercised(r,5));
 }
 @Test public void memory(){
  assertEquals(2184,TrialLab.expectedSlots(2048));
  assertEquals(2457,TrialLab.expectedSlots(2304));
  assertEquals(2304,LabMemory.choose(2304,5400,216,false));
  assertEquals(2048,LabMemory.choose(2304,5000,216,false));
  assertEquals(1536,LabMemory.choose(2048,4000,216,false));
  assertEquals(1024,LabMemory.choose(2048,3500,216,false));
  assertEquals(0,LabMemory.choose(2048,5000,216,true));
  assertEquals(0,LabMemory.choose(2048,3000,216,false));
  assertTrue(LabMemory.pressured(896,216,false));
  assertFalse(LabMemory.pressured(1024,216,false));
  assertTrue(LabMemory.pressured(1024,700,false));
  assertEquals(0,LabMemory.smaller(1024));
  assertEquals(1536,LabMemory.smaller(2048));
 }
 @Test public void regression(){
  assertFalse(TrialLab.within(.0010165,.0162428));
  assertTrue(TrialLab.within(.01,.01));
  long[][] times=new long[18][];times[0]=new long[32];
  times[0][0]=-1;times[0][1]=9999;
  assertTrue(TrialLab.summary(times,new int[]{2048}).contains("0/0 → 0/0 (7 pairs)"));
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
