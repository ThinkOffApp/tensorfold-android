package com.thinkoff.tensorfold;


import java.util.Arrays;
import static com.thinkoff.tensorfold.ChoiceLab.*;
import static com.thinkoff.tensorfold.PhoneLab.require;

/** Randomized crossover with a fresh engine per allocation. */
final class TrialLab {
 static final int BLOCKS=18;
 // Qwen4 has 40 main layers. The MTP sidecar is not part of decision prefill.
 static final int PROBE_ROWS=40*2;
 static final int[] LENGTH={16,14,14,10,9,9,18,38,9,17,13,23,21,21,15,17};
 static final int[] CREDIT=new int[BLOCKS],FLIP=new int[BLOCKS];
 static final int[][] ORDER=new int[BLOCKS][16];
 static final long SEED=0x5261009L;
 // Each pair gets one randomized input order, two fresh engine allocations,
 // randomized policy order and independent treatment flips.
 static {
  java.util.Random rng=new java.util.Random(SEED);
  for(int b=0;b<BLOCKS;b+=2){
   CREDIT[b]=b==16 || rng.nextBoolean()?0:1;
   CREDIT[b+1]=b==16?0:1-CREDIT[b];
   FLIP[b]=rng.nextInt(2); FLIP[b+1]=rng.nextInt(2);
   for(int group=0;group<16;group+=8){
    for(int i=0;i<8;i++){
     int k=group+rng.nextInt(i+1);
     ORDER[b][group+i]=ORDER[b][k];
     ORDER[b][k]=group+i;
    }
   }
   ORDER[b+1]=ORDER[b].clone();
  }
 }
 static int arm(int b,int position,int round){return (position&1)^round^FLIP[b];}
 static int mode(int id,int arm){return arm==0?0:LENGTH[id]<=18?7:6;}
 static int cut(int id){return id<8?58:RouteCases.CUT;}
 static int label(int id){return id<8?LABEL[id]:RouteCases.LABEL[id-8];}
 static final String[] INPUT={
  CASES[1],CASES[0],CASES[2],
  "Wonderful!", "Broken.", "Tuesday.",
  "The subscription was expensive and the support team ignored me.",
  "The server accepts JSON requests. Each record contains a date, a numeric identifier, and a list of strings. The response contains the number of records processed."
 };
 static final int[] LABEL={0,1,2,0,1,2,1,2};
 static String request(int id,int v,int credit,boolean diagnostic,boolean gpu){
  String raw=id<8?compact(INPUT[id]):RouteCases.request(id-8);
  return raw.replace("\"cut\":","\"variant\":"+v+",\"uniqueCredit\":"+(credit==1)+
    (diagnostic?",\"layerProbe\":true":"")+(gpu?",\"vkProbe\":true":"")+",\"cut\":");
 }
 // Status 0: Vulkan won through 17. Light was mixed. Moderate: HMX won from 14.
 static int cutoff(int thermal){
  if(thermal<0)return 17; // original dispatch when status is unavailable
  return thermal==0?18:thermal==1?16:14;
 }
 static String adaptive(String input,int thermal){
  String prefix="[{\"lab_choice\":true,";
  if(!input.startsWith(prefix))return input;
  return prefix+"\"threshold\":"+(input.contains("\"vkProbe\":true")?240:(input.contains("\"layerProbe\":true") || input.contains("\"finalProbe\":true"))?14:cutoff(thermal))+","+input.substring(prefix.length());
 }
 static int expectedSlots(int mb){return (int)(((long)mb<<20)/(983040L+12));}
 static void verify(Row row,int thermal,int mb,int id,int credit,boolean warm)throws Exception{
  String r=row.raw;
  int cutoff=thermal==240?240:cutoff(thermal);
  boolean target=field(r,"suffix")>=cutoff;
  require(field(r,"threshold")==cutoff && (field(r,"hmx")>0)==target
    && field(r,"gpuForced")==(target?0:1) && field(r,"fallback")==0,"dispatch mismatch");
  require(field(r,"slots")==expectedSlots(mb),"slot count mismatch");
  require(field(r,"lru")==0 && field(r,"pf")==2 && field(r,"decay")==98 && field(r,"uniqueCredit")==credit &&
    field(r,"hot")==0 && field(r,"ahead")==0 && field(r,"plain")==0,"unexpected policy");
  if(!warm)require(field(r,"reuse")==cut(id) && field(r,"savedChat")>0,"prefix or chat state lost");
 }
 static boolean within(double dp,double dm){return dp<=0.01 && dm<=0.01;}
 static boolean exercised(Row r,int v){
  String s=r.raw;
  return field(s,"direct")==(v&1) && field(s,"pad")==((v&1)&field(s,"suffix"))
    && (field(s,"merged")>0)==((v&2)!=0) && (field(s,"overlap")>0)==((v&4)!=0)
    && field(s,"depth")==0 && field(s,"replay")==0;
 }
 static String summary(long[][] scores,int[] sizes){
  StringBuilder out=new StringBuilder("2 GiB · p50 / p95 ms");
  for(int g=0;g<16;g+=8){
   out.append(g==0?"\nSentiment":"\nRouting");
   for(int arm=0;arm<2;arm++){
    long[] a=new long[BLOCKS*8];int n=0;
    for(int b=0;b<BLOCKS;b++)if(scores[b]!=null && sizes[b]==2048)
     for(int k=g;k<g+8;k++)if(scores[b][2*k]>=0 && scores[b][2*k+1]>=0)a[n++]=scores[b][2*k+arm];
    if(n==0){out.append(" unavailable");break;}
    a=Arrays.copyOf(a,n);
    out.append(arm==0?"  ":" → ").append(percentile(a,50)).append("/").append(percentile(a,95));
    if(arm==1)out.append(" (").append(n).append(" pairs)");
   }
  }
  return out.toString();
 }
}
