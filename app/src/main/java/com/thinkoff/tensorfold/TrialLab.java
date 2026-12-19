package com.thinkoff.tensorfold;

import android.app.ActivityManager;
import java.util.Arrays;
import static com.thinkoff.tensorfold.ChoiceLab.*;
import static com.thinkoff.tensorfold.PhoneLab.require;

/** Same workload, fresh engine at each real allocation, mirrored visit order. */
final class TrialLab {
 static final int[] BUDGETS={1024,2048,1536,2048,2048,1536,2048,1024};
 static final int PREP=3, MODES=8, COUNT=64;
 static final String[] INPUT={
  CASES[1],CASES[0],CASES[2],
  "Wonderful!", "Broken.", "Tuesday.",
  "The subscription was expensive and the support team ignored me.",
  "The server accepts JSON requests. Each record contains a date, a numeric identifier, and a list of strings. The response contains the number of records processed."
 };
 static final int[] LABEL={0,1,2,0,1,2,1,2};
 // Williams design. Balance position and immediate predecessor within each
 // block, then mirror the entire measurement order on the return visit.
 private static final int[] ORDER={0,1,7,2,6,3,5,4};
 static int index(int block,int j){return block<4?j:COUNT-1-j;}
 static int caseId(int block,int j){return index(block,j)/MODES;}
 static int mode(int block,int j){
  return (ORDER[index(block,j)%MODES]+caseId(block,j)+Math.min(block,7-block)*2)%MODES;
 }
 // The longest fixture compares a Vulkan-only pair and a guarded combined path.
 static boolean probe(int id,int v){return id==7 && (v==4 || v==5);}
 static int effective(int id,int v){return id==7 && v==7?6:v;}
 static String request(int id,int mode){
  return compact(INPUT[id]).replace("\"cut\":","\"variant\":"+effective(id,mode)+(probe(id,mode)?",\"vkProbe\":true":"")+",\"cut\":");
 }
 // Status 0: Vulkan won through 17. Light was mixed. Moderate: HMX won from 14.
 static int cutoff(int thermal){
  if(thermal<0)return 17; // original dispatch when status is unavailable
  return thermal==0?18:thermal==1?16:14;
 }
 static String adaptive(String input,int thermal){
  String prefix="[{\"lab_choice\":true,";
  if(!input.startsWith(prefix))return input;
  return prefix+"\"threshold\":"+(input.contains("\"vkProbe\":true")?240:cutoff(thermal))+","+input.substring(prefix.length());
 }
 static int expectedSlots(int mb){return (int)(((long)mb<<20)/(983040L+12));}
 static boolean enoughMemory(int mb,long available,long threshold,boolean low){
  return !low && available>=Math.max(threshold+256,mb+2200L);
 }
 static void verify(Row row,int thermal,int mb,boolean warm)throws Exception{
  String r=row.raw;
  int cutoff=thermal==240?240:cutoff(thermal);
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
   long[] times=new long[COUNT];
   Row[][] rows=new Row[INPUT.length][MODES];
   int right=0,hmx=0,invalid=0;
   for(int j=-PREP;j<COUNT;j++){
    boolean warm=j<0;
    int id=warm?j+PREP:caseId(block,j);
    int v=warm?0:mode(block,j);
    lab.tags=" pass=9 block="+block+" caseId="+id+" order="+j+" requestedVariant="+v+" warmup="+(warm?1:0);
    Row r=new Row(lab.infer(request(id,v)));
    verify(r,probe(id,v)?240:lab.dispatchStatus,mb,warm);
    require(field(r.raw,"variant")==effective(id,v),"wrong native variant");
    if(warm)continue;
    times[id*MODES+v]=lab.lastMs;
    rows[id][v]=r;
    if(r.winner==LABEL[id] && r.mass>=0.10)right++;
    hmx+=field(r.raw,"hmx");
   }
   lab.tags="";
   int changed=0,topChanges=0;
   double maxP=0,maxMass=0;
   for(int id=0;id<INPUT.length;id++)for(int v=0;v<MODES;v++){
    Row base=rows[id][0],r=rows[id][v];
    boolean top=field(r.raw,"top")==field(base.raw,"top");
    if(r.winner!=base.winner)changed++;
    if(!top)topChanges++;
    double dp=0,dm=Math.abs(r.mass-base.mass);
    for(int k=0;k<3;k++)dp=Math.max(dp,Math.abs(r.p[k]-base.p[k]));
    maxP=Math.max(maxP,dp);
    maxMass=Math.max(maxMass,dm);
    boolean path=exercised(r,effective(id,v)) && exercised(base,0);
    if(!path || !top || r.winner!=LABEL[id] || base.winner!=LABEL[id] ||
       Math.min(r.mass,base.mass)<0.10 || !within(dp,dm)){
     invalid++;
     times[id*MODES+v]=-1;
     lab.log("EXCLUDED block="+block+" caseId="+id+" requestedVariant="+v+
       " probabilityDelta="+dp+" massDelta="+dm+" path="+path+" topMatch="+top);
    }
   }
   lab.log("Matrix "+mb+" MiB block="+block+" reliable="+right+"/"+COUNT+
     " hmx="+hmx+" invalid="+invalid+" winnerChanges="+changed+" topChanges="+topChanges+
     " maxProbabilityDelta="+maxP+" maxMassDelta="+maxMass);
   require(lab.continued().equals(lab.baseline) && lab.lastPrefix==lab.controlReuse && lab.lastPrefix>0,"chat continuation changed");
   require(lab.loads==before+1,"unexpected reload");
   require(hmx>0 && hmx<COUNT,"accelerator coverage");
   lab.rejected+=invalid;
   lab.completed++;
   lab.scores[block]=times;
  }finally{
   lab.tags="";
   lab.inSweep=false;
  }
 }
 static boolean within(double dp,double dm){return dp<=0.01 && dm<=0.01;}
 static boolean exercised(Row r,int v){
  String s=r.raw;
  return field(s,"direct")==(v&1) && field(s,"pad")==((v&1)&field(s,"suffix"))
    && (field(s,"merged")>0)==((v&2)!=0) && (field(s,"overlap")>0)==((v&4)!=0)
    && field(s,"depth")==0 && field(s,"replay")==0;
 }
 static String summary(long[][] scores){
  StringBuilder s=new StringBuilder("Median ms · baseline → guarded");
  for(int mb:new int[]{1024,1536,2048}){
   s.append("\n").append(mb).append(" MiB  ");
   for(int v:new int[]{0,7}){
    int used=0;
    long[] times=new long[INPUT.length*4];
    for(int b=0;b<BUDGETS.length;b++)if(BUDGETS[b]==mb && scores[b]!=null)
     for(int i=0;i<INPUT.length;i++)if(scores[b][i*MODES]>=0 && scores[b][i*MODES+7]>=0)times[used++]=scores[b][i*MODES+v];
    if(used==0){s.append("unavailable");break;}
    Arrays.sort(times,0,used);
    s.append((times[(used-1)/2]+times[used/2])/2.0);
    if(v==0)s.append(" → ");else s.append(" (n=").append(used).append(" each)");
   }
  }
  return s.toString();
 }
}
