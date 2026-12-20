package com.thinkoff.tensorfold;
import android.app.*;
import android.content.*;
import android.os.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.json.*;
import java.util.concurrent.atomic.AtomicBoolean;

final class PhoneLab {
 static final AtomicBoolean active=new AtomicBoolean();
 final Activity a;
 final LabProfile profile;
 final String path;
 final File file;
 final String runId;
 AlertDialog dialog;
 volatile boolean stop;
 int failures,hmx,loads;
 boolean ready;
 PhoneLab(Activity a, String runId){this.a=a;this.runId=runId;profile=new LabProfile(a,runId);path=ModelSpec.QWEN4.path(a);file=last(a,runId);}
 static File last(Activity a, String runId){return new File(a.getFilesDir(),"lab10-"+runId+".txt");}
 static void copy(Activity a, String runId){
  try{
   String report=new String(Files.readAllBytes(last(a,runId).toPath()),StandardCharsets.UTF_8);
   if(report.length()>180000){
    String[] chunks=new String[(report.length()+149999)/150000];
    for(int i=0;i<chunks.length;i++)chunks[i]="Copy part "+(i+1)+" of "+chunks.length;
    new AlertDialog.Builder(a).setTitle("Copy report in parts").setItems(chunks,(d,i)->a.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("LocalFrontier test",report.substring(i*150000,Math.min(report.length(),(i+1)*150000))))).show();
    return;
   }
   a.getSystemService(ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("LocalFrontier test",report));
   android.widget.Toast.makeText(a,"Report copied",android.widget.Toast.LENGTH_SHORT).show();
  }catch(Exception e){android.widget.Toast.makeText(a,"Could not copy. Use Share report.",android.widget.Toast.LENGTH_LONG).show();}
 }
 static void share(Activity a, String runId){
  new AlertDialog.Builder(a).setTitle("Share "+runId+" test results").setItems(new String[]{"Profile ZIP · report, memory and timings","Text report only","Copy report"},(d,w)->{
   if(w==2)copy(a,runId);else send(a,w==0,runId);
  }).show();
 }
 static void send(Activity a,boolean detailed,String runId){
  try{
   File dir=new File(ShareProvider.folder(a),java.util.UUID.randomUUID().toString());
   dir.mkdirs();
   File copy=new File(dir,detailed?"LF-Lab10-"+runId+"-profile.zip":"LF-Lab10-"+runId+"-test.txt");
   if(detailed) LabProfile.zip(a,copy,runId); else Files.copy(last(a,runId).toPath(),copy.toPath());
   android.net.Uri uri=ShareProvider.uriFor(a,copy);
   Intent i=new Intent(Intent.ACTION_SEND).setType(detailed?"application/zip":"text/plain").putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
   i.setClipData(ClipData.newUri(a.getContentResolver(),"Report",uri));
   a.startActivity(Intent.createChooser(i,"Share test report"));
  }catch(Exception e){android.widget.Toast.makeText(a,e.toString(),android.widget.Toast.LENGTH_LONG).show();}
 }
 void start(){
  if(!active.compareAndSet(false,true))return;
  dialog=new AlertDialog.Builder(a).setTitle("LocalFrontier tests").setMessage("Preparing…").setCancelable(false).setNegativeButton("Stop",null).show();
  dialog.getWindow().addFlags(128);
  dialog.getButton(-2).setOnClickListener(v->{stop=true;dialog.setMessage("Stopping…");EngineBridge.stop();});
  new Thread(this::run,"phone-lab").start();
 }
 void log(String line){
  try(FileOutputStream out=new FileOutputStream(file,true)){out.write((line+"\n").getBytes(StandardCharsets.UTF_8));}
  catch(IOException e){throw new RuntimeException(e);}
 }
 interface Check {void run()throws Exception;}
 void check(String title,Check test){
  if(stop)return;
  a.runOnUiThread(()->dialog.setMessage(title+"\n\nKeep this screen open. First load can take several minutes."));
  log("\nBEGIN "+title+" "+java.time.Instant.now());
  profile.phase(title);
  profile.sample("start",true);
  Trace.beginSection("LF "+title);
  long start=SystemClock.elapsedRealtime();
  try{test.run();log(stop?"STOPPED":"PASS");}
  catch(Exception e){failures++;log("FAIL "+android.util.Log.getStackTraceString(e));}
  finally{ Trace.endSection(); }
  long end=SystemClock.elapsedRealtime();
  profile.sample("end",true);
  ActivityManager.MemoryInfo mem=new ActivityManager.MemoryInfo();
  a.getSystemService(ActivityManager.class).getMemoryInfo(mem);
  log("elapsed_ms="+(end-start)+" available_MiB="+(mem.availMem>>20)+" pss_KiB="+Debug.getPss()+" thermal="+(Build.VERSION.SDK_INT>=29?a.getSystemService(PowerManager.class).getCurrentThermalStatus():-1));
 }
 ActivityManager.MemoryInfo memory(){
  ActivityManager.MemoryInfo mem=new ActivityManager.MemoryInfo();
  a.getSystemService(ActivityManager.class).getMemoryInfo(mem);
  return mem;
 }
 void guard()throws IOException{
  long start=SystemClock.elapsedRealtime();
  while(!stop && profile.thermal()>=3){
   if(profile.thermal()>=4 || SystemClock.elapsedRealtime()-start>300000){
    stop=true;throw new IOException("Thermal stop");
   }
   a.runOnUiThread(()->dialog.setMessage("Paused for Android thermal status. Waiting for the phone to cool."));
   profile.sample("thermal_pause",false);
   SystemClock.sleep(1000);
  }
  require(!stop,"stopped");
 }
 void run(){
  String summary="Interrupted";
  try{
   Files.write(file.toPath(),new byte[0]);
   log("LF lab v10 pass="+runId+" seed="+TrialLab.SEED+" BF16 fbfbb83 / a9e3f7a "+Build.MODEL+" Android "+Build.VERSION.SDK_INT+" SoC "+(Build.VERSION.SDK_INT>=31?Build.SOC_MODEL:Build.HARDWARE)+" Fast mode, HMX eligible="+EngineSetup.npuChipKnown());
   trim.set(false);
   log("16 core blocks at 2048 MiB, two optional 2304 MiB blocks. Paired token vs chunk credit, guarded direct scoring through 18 new tokens. Route labels A direct, B main model, C tool.");
   log("MTP sidecar="+new File(path,"mtp_experts_nvfp4.safetensors").length()+" packed_bytes="+new File(path,"experts_q2.bin").length());
   profile.start();EngineBridge.reset();log("Engine reset before pass");
   McpSettings.Selected target=McpSettings.selected; if(target!=null)check("Remote MCP discovery",()->{try{log("operations="+target.remote.list().size());}catch(Exception e){throw new IOException("Remote discovery failed");}});
   check("1/24 · MCP discovery and lookup",()->McpLab.test(this,false));
   check("2/24 · Qwen4 installation",()->{
    JSONArray files=new JSONObject(new String(read(a.getAssets().open("qwen4.manifest.json")),"UTF-8")).getJSONArray("files");
    for(int i=0;i<files.length();i++){
     JSONObject f=files.getJSONObject(i);
     if(new File(path,f.getString("path")).length()!=f.getLong("size"))throw new IOException("Install Qwen4 first. Missing or incomplete "+f.getString("path"));
    }
    ready=true;
   });
   if(ready){
    check("3/24 · Qwen4 MCP round trips",()->{
     for(int n=0;n<3;n++){
      guard();
      long start=SystemClock.elapsedRealtime();
      McpLab.test(this,true);
      log("MCP_LIVE index="+n+" elapsed_ms="+(SystemClock.elapsedRealtime()-start));
     }
    });
    check("4/24 · Uninterrupted chat",()->{chat();baseline=continued();controlReuse=lastPrefix;require(controlReuse>0,"no reuse on uninterrupted control");});
    for(int b=0;b<TrialLab.BLOCKS && !stop;b++){
     if(b==16){
    check("21/24 · Cache release and reload",()->{
     if(completed==0 || cap<=1024 || budget<=1024){log("SKIP release drill");return;}
     int count=loads;
     release("drill");
     budget=1024;
     ActivityManager.MemoryInfo m=memory();
     if(LabMemory.choose(1024,m.availMem>>20,m.threshold>>20,m.lowMemory)==0){log("SKIP reload reserve");return;}
     long start=SystemClock.elapsedRealtime();
     chat();require(loads==count+1 && continued().equals(baseline),"reload verification");
     log("RELOAD budget=1024 chat_ms="+(SystemClock.elapsedRealtime()-start));
    });
     }
     final int block=b;
     check((5+b+(b>=16?1:0))+"/24 · Target "+(b<16?2048:2304)+" MiB · "+(b+1)+"/18",()->TrialLab.sweep(this,block));
    }
    check("24/24 · Validate sweep",()->{
     log("Completed blocks="+completed+" skipped="+skipped+" verified allocations="+budgets+"/"+profile.sequence);
     require(profile.valid>0 && profile.valid==profile.decisions,"binary trace incomplete");
     require(hmx>0 && fallbacks==0,"Hexagon coverage");
     require(budgets>0 && budgets==profile.sequence,"cache allocation mismatch");
     require(completed+skipped==TrialLab.BLOCKS && completed>0,"incomplete cache sweep");
     require(profile.valid>=completed*34,"missing decisions");
     require(probes==2,"diagnostics incomplete");
    });
   }else log("SKIP 3–24. Complete the Qwen4 download.");

   if(profile.lastAllocation!=null) log(profile.lastAllocation);
   log(profile.summary());
   summary=(stop?"Stopped":ready?"Finished":"Qwen4 installation required")+" pass="+runId+"\nStructural failures: "+failures+"\nExcluded pairs: "+rejected+"\nHexagon chunks: "+hmx+"\nEngine initializations: "+loads+"\nSkipped blocks: "+skipped+"\n"+TrialLab.summary(scores,sizes);
   log(summary);
  }catch(Exception | LinkageError e){summary=e.toString();log("FAIL "+summary);}
  finally{
   try{EngineBridge.reset();}finally{active.set(false);}
   final String message=summary;
   a.runOnUiThread(()->{if(!a.isDestroyed()){dialog.dismiss();new AlertDialog.Builder(a).setTitle("Test report").setMessage(message).setPositiveButton("Copy report",(d,w)->copy(a,runId)).setNeutralButton("Share ZIP",(d,w)->send(a,true,runId)).setNegativeButton("Close",null).show();}});
  }
 }
 String tags="";
 int rejected,budgets,probes,layers,cap=LabMemory.EXTRA,budget=1024,dispatchStatus,completed,skipped;
 boolean inSweep;
 final int[] sizes=new int[TrialLab.BLOCKS];
 final long[][] scores=new long[TrialLab.BLOCKS][];
 String baseline;

 long lastMs;
 int lastPrefix,fallbacks,controlReuse;
 String prior;
 String continued()throws Exception{
  String s=infer("[{\"role\":\"user\",\"content\":\"Reply with only the result of 17 plus 25.\"},{\"role\":\"assistant\",\"content\":"+JSONObject.quote(prior)+"},{\"role\":\"user\",\"content\":\"Add one to your previous answer. Reply with the number only.\"}]");
  require(s.contains("43"),"expected 43");return s;
 }
 String chat()throws Exception{
  String s=infer("[{\"role\":\"user\",\"content\":\"Reply with only the result of 17 plus 25.\"}]");
  prior=s;require(s.contains("42"),"expected 42");return s;
 }
 static void require(boolean ok,String why)throws IOException{if(!ok)throw new IOException(why);}
 static byte[] read(InputStream in)throws IOException{
  try(InputStream stream=in){ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] buf=new byte[8192];int n;while((n=stream.read(buf))!=-1)b.write(buf,0,n);return b.toByteArray();}
 }
 static final AtomicBoolean trim=new AtomicBoolean();
 static final class Pressure extends IOException {}
 void release(String reason){
  profile.sample("before_release",true);
  long before=Debug.getPss(),start=SystemClock.elapsedRealtime();
  EngineBridge.reset();
  long elapsed=SystemClock.elapsedRealtime()-start;
  long after=Debug.getPss();
  profile.sample("after_release",true);
  log("RELEASE reason="+reason+" oldMiB="+budget+" beforeKiB="+before+" afterKiB="+after+" elapsed_ms="+elapsed);
 }
 void pressureCheck()throws IOException{
  ActivityManager.MemoryInfo mem=memory();
  if(trim.getAndSet(false) || LabMemory.pressured(mem.availMem>>20,mem.threshold>>20,mem.lowMemory)){
   cap=Math.min(cap,LabMemory.smaller(budget));
   release("pressure");
   if(cap==0)stop=true;
   throw new Pressure();
  }
 }
 String infer(String input)throws Exception{
  guard();
  pressureCheck();
  dispatchStatus=profile.thermal();
  String request=TrialLab.adaptive(input,dispatchStatus);
  String meta=tags+" requestedMiB="+budget+" thermalStart="+dispatchStatus;
  byte[][] traceData={null};
  File stderr=new File(a.getCacheDir(),"engine-stderr.log");
  long pos=stderr.length();lastPrefix=0;
  String[] result={""};long[] ttft={-1};
  if(!input.startsWith("[{\"lab_choice\""))log("request "+input);
  profile.sequence++;
  if(!tags.isEmpty()){
   final String status=profile.stage+"\n\nRequest "+profile.sequence+" · Keep this screen open";
   a.runOnUiThread(()->{if(!stop && dialog.isShowing())dialog.setMessage(status);});
  }
  profile.sample("before",false);
  Trace.beginSection("LF infer "+profile.sequence);
  long start=SystemClock.elapsedRealtimeNanos();
  try{
   require(EngineBridge.tryGenerate(path,request,()->{EngineSetup.apply(a,true,96);
    try{android.system.Os.setenv("TF_VK_CACHE_MB",Integer.toString(budget),true);}
    catch(android.system.ErrnoException e){throw new IllegalStateException(e);}
    LabProfile.enableTiming(true);},bytes->{
    if(ttft[0]<0)ttft[0]=(SystemClock.elapsedRealtimeNanos()-start)/1000000;
    result[0]=new String(bytes,StandardCharsets.UTF_8);
    if(result[0].startsWith("LAB "))traceData[0]=LabProfile.keys();
   }),"engine busy");
  }finally{
   long finish=SystemClock.elapsedRealtimeNanos();
   lastMs=(finish-start)/1000000;
   Trace.endSection();
   LabProfile.enableTiming(false);
   profile.sample("after",false);
   profile.request(start,finish,meta);
   profile.memory(result[0]);
   if(result[0].startsWith("LAB "))try{profile.saveKeys(traceData[0],result[0]);}
   catch(Exception e){log("TRACE_ERROR seq="+profile.sequence+" "+e.getMessage());}
   if(result[0].startsWith("LAB "))log("seq="+profile.sequence+" wall_ms="+lastMs+meta+" "+result[0]);
   else log("seq="+profile.sequence+" first_callback_ms="+ttft[0]+" total_ms="+lastMs+meta+" output="+result[0]);
   if(stderr.exists())try(FileInputStream stream=new FileInputStream(stderr)){
    stream.getChannel().position(pos);
    BufferedReader r=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8));
    String s;
    while((s=r.readLine())!=null){
     if(s.startsWith("LAB_LAYER ")){layers++;profile.nativeLine(s);}
     if(s.startsWith("VK_PREFILL_PROF ")||s.startsWith("LAB_ALLOC ")||s.startsWith("LAB_CHUNK "))profile.nativeLine(s);
     if(s.startsWith("LAB_ALLOC ")){
      int count=ChoiceLab.field(s,"slots");
      if(count==TrialLab.expectedSlots(budget) && ChoiceLab.field(s,"budgetMiB")==budget
           && ChoiceLab.field(s,"expertSubsetKiB")==count*983052L/1024)budgets++;
     }
     if(s.startsWith("LAB_CHUNK hmx=1"))hmx++;
     if(s.startsWith("VK_CHAT_PROFILE "))lastPrefix=ChoiceLab.field(s,"prefix_reused");
     if(s.startsWith("VK_HMX_FALLBACK_GPU"))fallbacks++;
     if(s.startsWith("VK_ENGINE_READY"))loads++;
     if(s.matches("^(LAB_CHUNK|VK_ENGINE_READY|VK_CHAT_PROFILE|VK_CHAT_DONE|VK_CHAT_ERROR|VK_HMX_FALLBACK_GPU) .*"))log(s);
    }
   }
  }
  pressureCheck();
  require(!result[0].isEmpty(),"no output");return result[0];
 }
}
