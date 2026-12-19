package com.thinkoff.tensorfold;

import android.app.ActivityManager;
import java.util.Arrays;
import static com.thinkoff.tensorfold.ChoiceLab.*;
import static com.thinkoff.tensorfold.PhoneLab.require;

/** Same workload, fresh engine at each real allocation, mirrored visit order. */
final class TrialLab {
 static final int[] BUDGETS={1024,2048,768,1536,1536,768,2048,1024};
 static final int PREP=3, COUNT=12;
 // First and last triplets repeat the three changing-input cases from Lab 6.
 static final String[] INPUT={
  CASES[1],CASES[0],CASES[2],
  "Wonderful!", "Broken.", "Tuesday.",
  "The new keyboard feels excellent and sounds great.",
  "The subscription was expensive and the support team ignored me.",
  "The server accepts JSON requests. Each record contains a date, a numeric identifier, and a list of strings. The response contains the number of records processed.",
  CASES[1],CASES[0],CASES[2]
 };
 // Status 0: Vulkan won through 17. Light was mixed. Moderate: HMX won from 14.
 static int cutoff(int thermal){
  if(thermal<0)return 17; // original dispatch when status is unavailable
  return thermal==0?18:thermal==1?16:14;
 }
 static String adaptive(String input,int thermal){
  String prefix="[{\"lab_choice\":true,";
  if(!input.startsWith(prefix))return input;
  return prefix+"\"threshold\":"+cutoff(thermal)+","+input.substring(prefix.length());
 }
 static int expectedSlots(int mb){return (int)(((long)mb<<20)/(983040L+12));}
 static boolean enoughMemory(int mb,long available,long threshold,boolean low){
  return !low && available>=Math.max(threshold+256,mb+2200L);
 }
 static void verify(Row row,int thermal,int mb,boolean warm)throws Exception{
  String r=row.raw;
  int cutoff=cutoff(thermal);
  boolean target=field(r,"suffix")>=cutoff;
  require(field(r,"threshold")==cutoff && (field(r,"hmx")>0)==target
    && field(r,"gpuForced")==(target?0:1) && field(r,"fallback")==0,"dispatch mismatch");
  require(field(r,"slots")==expectedSlots(mb),"slot count mismatch");
  require(field(r,"lru")==0 && field(r,"pf")==2 && field(r,"decay")==98 &&
    field(r,"hot")==0 && field(r,"ahead")==0 && field(r,"plain")==0,"unexpected policy");
  if(!warm)require(field(r,"reuse")==58 && field(r,"savedChat")>0,"prefix or chat state lost");
 }
 static void sweep(PhoneLab lab,int block)throws Exception{
  int mb=BUDGETS[block];
  lab.guard();
  EngineBridge.reset();
  lab.budget=mb;
  lab.profile.sample("reset",true);
  ActivityManager.MemoryInfo mem=lab.memory();
  long avail=mem.availMem>>20;
  lab.log("CACHE block="+block+" budget="+mb+" available_MiB="+avail);
  if(!enoughMemory(mb,avail,mem.threshold>>20,mem.lowMemory)){
   lab.skipped++;
   lab.log("SKIP block="+block+" insufficient available memory for "+mb+" MiB");
   return;
  }
  lab.inSweep=true;
  try{
   int before=lab.loads;
   lab.chat();
   require(lab.loads==before+1,"fresh engine required");
   long[] times=new long[COUNT],shortTimes=new long[6];
   int right=0,hmx=0,miss=0,loads=0;
   for(int j=-PREP;j<COUNT;j++){
    boolean warm=j<0;
    int id=warm?j+PREP:j;
    lab.tags=" pass=7 block="+block+" caseId="+id+" warmup="+(warm?1:0);
    Row r=new Row(lab.infer(ChoiceLab.compact(INPUT[id])));
    verify(r,lab.dispatchStatus,mb,warm);
    if(warm)continue;
    times[j]=lab.lastMs;
    if(j<3 || j>=9)shortTimes[j<3?j:j-6]=lab.lastMs;
    if(r.winner==id%3 && r.mass>=0.10)right++;
    hmx+=field(r.raw,"hmx");
    miss+=field(r.raw,"misses");
    loads+=field(r.raw,"loads");
   }
   lab.tags="";
   lab.log(stats("Cache "+mb+" MiB block="+block,times)+" reliable="+right+"/"+COUNT+
     " hmx="+hmx+" misses="+miss+" loads="+loads);
   lab.log(stats("Short "+mb+" MiB",shortTimes));
   require(lab.continued().equals(lab.baseline) && lab.lastPrefix==lab.controlReuse && lab.lastPrefix>0,"chat continuation changed");
   require(lab.loads==before+1,"unexpected reload");
   require(right==COUNT && hmx>0 && hmx<COUNT,"accuracy or accelerator coverage");
   lab.completed++;
   lab.scores[block]=times;
  }finally{
   lab.tags="";
   lab.inSweep=false;
  }
 }
 static String summary(long[][] scores){
  StringBuilder s=new StringBuilder("Median ms · mixed inputs");
  for(int mb:new int[]{768,1024,1536,2048}){
   int used=0;
   long[] times=new long[COUNT*2];
   for(int b=0;b<BUDGETS.length;b++)if(BUDGETS[b]==mb && scores[b]!=null){
    System.arraycopy(scores[b],0,times,used,COUNT);
    used+=COUNT;
   }
   s.append("\n").append(mb).append(" MiB  ");
   if(used==0)s.append("unavailable");
   else {
    Arrays.sort(times,0,used);
    s.append((times[used/2-1]+times[used/2])/2.0).append(" (n=").append(used).append(")");
   }
  }
  return s.toString();
 }
}
