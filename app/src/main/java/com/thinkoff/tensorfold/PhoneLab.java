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
 static final String DEVELOPMENT_PACKAGE = "com.thinkoff.tensorfold.lab";
 static final AtomicBoolean active=new AtomicBoolean();
 final Activity a;
 final LabProfile profile;
 String path;
 final File file;
 final String runId;
 HiddenLab hidden;
 StreamLab streams;
 QuickLab finals;
 CalloTurn.Capture activeCapture;
 String admission(){return finals!=null?"1/17":streams!=null?"1/14":hidden!=null?"1/9":"2/22";}
 static final String CURRENT="development";
 final ChatOptions options;
 static String dirName(String id){
  if(CURRENT.equals(id))return "lab-"+id;
  String number=id.matches("beta[0-9]+")?id.substring(4):
    "final".equals(id)?"18":"streams".equals(id)?"17":"hidden".equals(id)?"16":"15";
  return "lab"+number+"-"+id;
 }
 static String label(String id){
  if(CURRENT.equals(id))return "Development lab";
  if(id.startsWith("beta"))return "Beta "+id.substring(4);
  return "final".equals(id)?"Beta 18":id;
 }
 static java.util.List<String> reports(Activity a){
  java.util.List<String> ids=new java.util.ArrayList<>();
  File[] files=a.getFilesDir().listFiles();
  if(files!=null)for(File f:files){
   String name=f.getName();
   if(!name.matches("lab[0-9]*-(development|beta[0-9]+|final|streams|hidden|room|cold)\\.txt"))continue;
   String id=name.substring(name.indexOf('-')+1,name.length()-4);
   if(f.equals(last(a,id)) && f.isFile())ids.add(id);
  }
  ids.sort((left,right)->Long.compare(last(a,right).lastModified(),last(a,left).lastModified()));
  return ids;
 }
 AlertDialog dialog;
 volatile boolean stop;
 volatile CalloTurn.Signal signal=new CalloTurn.Signal();
 int abortLayer=-1;
 boolean sliced;
 int failures,hmx,loads;
 boolean installed,ready;
 String startupDetail="";
 boolean developmentBuild(){return DEVELOPMENT_PACKAGE.equals(BuildConfig.APPLICATION_ID);}
 PhoneLab(Activity a,String runId,ChatOptions options){
  this.a=a;
  this.runId=runId;
  this.options=options;
  if(developmentBuild()){budget=EngineSetup.HOT_MIB;finals=new QuickLab(this);}
  if("streams".equals(runId))streams=new StreamLab(this);
  if("hidden".equals(runId))hidden=new HiddenLab(this);
  profile=new LabProfile(a,runId);
  file=last(a,runId);
 }

 // Resolve the same manifest and shared shard mappings as chat. A packed expert
 // cache alone cannot supply the model's non-expert weights.
 static void verifyFiles(File dir,ModelDownloader.Manifest manifest)throws IOException{
  java.util.Map<String,ModelStore.Mapping> mappings=ModelStore.readMap(dir);
  for(ModelDownloader.ManifestFile entry:manifest.files){
   ModelStore.Mapping mapped=mappings.get(entry.path);
   if(mapped!=null && (mapped.size!=entry.size || !mapped.sha256.equalsIgnoreCase(entry.sha256)
           || !mapped.file.isFile()))throw new IOException("Check the mapping for "+entry.path);
  }
  for(ModelCheck.FileResult result:ModelCheck.sizes(dir,manifest.files).files){
   if(result.state==ModelCheck.State.MISSING)throw new IOException("Missing "+result.path);
   if(result.state==ModelCheck.State.WRONG_SIZE)throw new IOException("Incomplete "+result.path);
  }
  if(!new File(dir,"config.json").isFile() || !new File(dir,"tokenizer.json").isFile())
   throw new IOException("Missing configuration or tokenizer");
  if(!ModelDownloader.sourcedConfirmed(dir,manifest) || !DraftHeadBuilder.present(dir))
   throw new IOException("Draft head needs preparation");
 }
 private void selectInstalledQwen4()throws IOException{
  java.util.List<ModelSpec> order=new java.util.ArrayList<>(ModelSpec.QWEN_VARIANTS);
  ModelSpec selected=ModelSpec.current(a);
  if(order.remove(selected))order.add(0,selected);
  StringBuilder errors=new StringBuilder();
  for(ModelSpec spec:order){
   if(stop)return;
   try{
    File dir=spec.dir(a);
    if(dir==null || !dir.isDirectory())throw new IOException("Not installed");
    ModelDownloader.Manifest manifest=ModelDownloader.loadManifest(a,spec);
    verifyFiles(dir,manifest);
    path=dir.getAbsolutePath();
    log("model="+spec.id+" revision="+manifest.revision+" files="+manifest.files.size());
    log("MTP sidecar="+new File(dir,"mtp_experts_nvfp4.safetensors").length()+" packed_bytes="+new File(dir,"experts_q2.bin").length());
    installed=true;
    return;
   }catch(Exception e){
    errors.append(spec.label).append(" · ").append(e.getMessage()).append('\n');
    log("Unavailable "+spec.id+" "+e);
   }
  }
  startupDetail=errors+"Open Model and use Download or Resume.";
  throw new IOException(startupDetail);
 }
 static File last(Activity a, String runId){return new File(a.getFilesDir(),dirName(runId)+".txt");}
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
 static File charts(Activity a,String runId){
  if(!DEVELOPMENT_PACKAGE.equals(BuildConfig.APPLICATION_ID))return null;
  File report=last(a,runId);
  File html=new File(report.getParentFile(),"LF-"+runId+"-performance.html");
  return report.isFile() && html.isFile() && html.lastModified()>=report.lastModified()?html:null;
 }
 static void openCharts(Activity a,String runId){
  File html=charts(a,runId);
  if(html==null){android.widget.Toast.makeText(a,"No charts for this run",android.widget.Toast.LENGTH_SHORT).show();return;}
  try{
   File copy=new File(ShareProvider.folder(a),java.util.UUID.randomUUID()+"/"+html.getName());
   copy.getParentFile().mkdirs();
   Files.copy(html.toPath(),copy.toPath(),java.nio.file.StandardCopyOption.REPLACE_EXISTING);
   android.net.Uri uri=ShareProvider.uriFor(a,copy);
   a.startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(uri,"text/html").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
  }catch(Exception e){android.widget.Toast.makeText(a,e.toString(),android.widget.Toast.LENGTH_LONG).show();}
 }
 static void share(Activity a, String runId){
  boolean available=charts(a,runId)!=null;
  String[] opts=available?new String[]{"Profile ZIP","Text report","Copy report","Open charts"}:
                          new String[]{"Profile ZIP","Text report","Copy report"};
  new AlertDialog.Builder(a).setTitle(label(runId)+" results").setItems(opts,(d,w)->{
   if(w==2)copy(a,runId);
   else if(w==3)openCharts(a,runId);
   else send(a,w==0,runId);
  }).show();
 }
 static void send(Activity a,boolean detailed,String runId){
  try{
   File dir=new File(ShareProvider.folder(a),java.util.UUID.randomUUID().toString());
   dir.mkdirs();
   String base="LF-"+runId;
   File copy=new File(dir,base+(detailed?"-profile.zip":"-test.txt"));
   if(detailed) LabProfile.zip(a,copy,runId); else Files.copy(last(a,runId).toPath(),copy.toPath());
   android.net.Uri uri=ShareProvider.uriFor(a,copy);
   Intent i=new Intent(Intent.ACTION_SEND).setType(detailed?"application/zip":"text/plain").putExtra(Intent.EXTRA_STREAM,uri).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
   i.setClipData(ClipData.newUri(a.getContentResolver(),"Report",uri));
   a.startActivity(Intent.createChooser(i,"Share test report"));
  }catch(Exception e){android.widget.Toast.makeText(a,e.toString(),android.widget.Toast.LENGTH_LONG).show();}
 }
 void start(){
  if(!active.compareAndSet(false,true))return;
  dialog=new AlertDialog.Builder(a).setTitle(label(runId)).setMessage("Preparing…").setCancelable(false).setNegativeButton("Stop",null).show();
  dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
  dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener(v->{
   v.setEnabled(false);
   stop=true;
   dialog.setMessage("Stopping… Saving the report.");
   signal.cancel();
  });
  started=SystemClock.elapsedRealtime();
  refreshProgress();
  new Thread(this::run,"phone-lab").start();
 }
 private long started;
 private volatile String phase="Preparing…";
 private void refreshProgress(){
  if(stop || !dialog.isShowing() || a.isDestroyed())return;
  String elapsed=android.text.format.DateUtils.formatElapsedTime((SystemClock.elapsedRealtime()-started)/1000);
  dialog.setMessage(phase+"\n\n"+elapsed+" elapsed"+profile.conditions+"\nKeep this screen open.");
  dialog.getWindow().getDecorView().postDelayed(this::refreshProgress,1000);
 }
 void log(String line){
  try(FileOutputStream out=new FileOutputStream(file,true)){out.write((line+"\n").getBytes(StandardCharsets.UTF_8));}
  catch(IOException e){throw new RuntimeException(e);}
 }
 interface Check {void run()throws Exception;}
 void check(String title,Check test){
  if(stop)return;
  progress(title);
  log("\nBEGIN "+title+" "+java.time.Instant.now());
  profile.phase(title);
  profile.sample("start",true);
  Trace.beginSection("LF "+title);
  long start=SystemClock.elapsedRealtime();
  try{test.run();log(stop?"STOPPED":"PASS");}
  catch(Exception e){if(stop)log("STOPPED");else{failures++;log("FAIL "+android.util.Log.getStackTraceString(e));}}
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
 // Thermal feedback and condition tool: https://github.com/brianreborn/tensorfold-android/issues/4
 // Observe pause and recovery here. Keep benchmark prompts fixed and never run inference while paused.
 void guard()throws IOException{
  long start=SystemClock.elapsedRealtime();
  String prior=phase;
  while(!stop && profile.thermal()>=3){
   if(profile.thermal()>=4 || SystemClock.elapsedRealtime()-start>300000){
    stop=true;throw new IOException("Thermal stop");
   }
   progress("Paused while the phone cools.");
   profile.sample("thermal_pause",false);
   SystemClock.sleep(1000);
  }
  progress(prior);
  require(!stop,"stopped");
 }
 boolean awaitMemory()throws IOException {
  // The smaller startup reserve applies only to the known packed, 12 GB SM8850 path.
  ActivityManager.MemoryInfo first=memory();
  boolean packed=EngineSetup.npuChipKnown() && (first.totalMem>>20)>=10240 &&
      new File(path,"experts_q2.bin").length()==10360983552L;
  LabMemory.Admission gate=new LabMemory.Admission(packed,budget);
  long start=SystemClock.elapsedRealtime();
  profile.phase(admission()+" · Memory admission");
  while(!stop){
   guard();
   ActivityManager.MemoryInfo m=memory();
   long free=m.availMem>>20,threshold=m.threshold>>20;
   boolean trimmed=trim.getAndSet(false);
   boolean admit=gate.sample(free,threshold,m.lowMemory,trimmed);
   long elapsed=SystemClock.elapsedRealtime()-start;
   log("ADMISSION elapsed_ms="+elapsed+" available_MiB="+free+" threshold_MiB="+threshold+
       " low="+m.lowMemory+" trim="+trimmed+" packedS26="+packed+" minimum_MiB="+gate.minimum+
       " stable="+gate.stable+" admitted="+admit);
   if(admit){
    profile.sample("admission",true);
    return true;
   }
   startupDetail=free+" MiB available, "+gate.minimum+" MiB needed for "+LabMemory.Admission.SAMPLES+" consecutive samples."+
     (m.lowMemory || trimmed?" Android reported memory pressure.":"");
   if(elapsed>=LabMemory.Admission.WAIT_SECONDS*1000L){
    profile.sample("admission_timeout",true);
    return false;
   }
   String progress=admission()+" · Qwen4 files verified. Checking memory.\n\n"+startupDetail+
       "\nStable samples "+gate.stable+"/"+LabMemory.Admission.SAMPLES+
       " · Retrying for up to "+(LabMemory.Admission.WAIT_SECONDS-elapsed/1000)+" s";
   progress(progress);
   SystemClock.sleep(1000);
  }
  return false;
 }
 void run(){
  EngineBridge.bind(signal);
  String summary="Interrupted";
  try{
   Files.write(file.toPath(),new byte[0]);
   int protocol=finals!=null?31:streams!=null?17:hidden==null?15:16;
   log("LF lab v"+protocol+" pass="+runId+" build="+BuildConfig.VERSION_NAME+" ("+BuildConfig.VERSION_CODE+") "+Build.MODEL+" Android "+Build.VERSION.SDK_INT+" SoC "+(Build.VERSION.SDK_INT>=31?Build.SOC_MODEL:Build.HARDWARE)+" Fast mode, HMX eligible="+EngineSetup.npuChipKnown());
   trim.set(false);
   log(finals!=null?"512 MiB experts and 512 MiB shared checkpoint limit. Adaptive. Callo 0.3.2. 96 answer tokens, 192 for HumanEval. Target 50% less total time. No remote tools.":streams!=null?"Fixed 2048 MiB. Decode only. Both MTP lanes. Four policies, 256 tokens.":hidden==null?"Fixed 2048 MiB, token credit. Routing 0 direct, 1 main, 2 tool. Partial trim last.":
       "Fixed 2048 MiB. Layer 0 residuals. Calibration cases are synthetic. No remote tools.");
   log("Callo settings "+options.calloSummary().replace('\n',' '));
   profile.start();EngineBridge.reset();log("Engine reset before pass");
   if(finals==null && hidden==null && streams==null){
    McpSettings.Selected target=McpSettings.selected; if(target!=null)check("Remote MCP discovery",()->log("mcp_bindings="+target.bindings.size()));
    check("1/22 · MCP discovery and lookup",()->McpLab.test(this,false));
   }
   check(admission()+" · Qwen4 installation",this::selectInstalledQwen4);
   if(installed && !stop)ready=awaitMemory();
   if(ready && !stop && finals!=null){
    finals.run();
   }else if(ready && !stop && streams!=null){
    streams.run();
   }else if(ready && !stop && hidden!=null){
    check("2/9 · Chat state",()->{chat();baseline=continued();controlReuse=lastPrefix;require(controlReuse>0,"no reuse on uninterrupted control");});
    hidden.run();
   }else if(ready && !stop){
    check("3/22 · Qwen4 MCP round trips",()->{
     for(int n=0;n<3;n++){
      guard();
      long start=SystemClock.elapsedRealtime();
      McpLab.test(this,true);
      log("MCP_LIVE index="+n+" elapsed_ms="+(SystemClock.elapsedRealtime()-start));
     }
    });
    check("4/22 · Uninterrupted chat",()->{chat();baseline=continued();controlReuse=lastPrefix;require(controlReuse>0,"no reuse on uninterrupted control");});
    suite.run();
   }else log((finals!=null?"SKIP 2–17. ":streams!=null?"SKIP 2–14. ":hidden==null?"SKIP 3–22. ":"SKIP 2–9. ")+(stop?"Stopped":installed?"Memory wait expired. "+startupDetail:"Qwen4 file check failed."));

   if(profile.lastAllocation!=null) log(profile.lastAllocation);
   log(profile.summary());
   if(!ready){
    summary=(stop?"Stopped":installed?"Qwen4 files verified. Memory wait expired.\n"+startupDetail+
        "\nClose unused apps and retry.":"Qwen4 file check failed.\n"+startupDetail)+
        "\nInference did not start. No routing, Hexagon or trim results.";
   }else{
    summary=(stop?"Stopped":"Finished")+" pass="+runId+"\nStructural failures: "+failures+
        "\nHexagon chunks: "+hmx+"\nEngine initializations: "+loads+"\n"+(finals!=null?finals.summary():streams!=null?streams.summary():hidden==null?suite.summary():hidden.summary());
   }
   log(summary);
   if(developmentBuild()&&summary.startsWith("Finished"))try{LabCharts.write(file,runId);}catch(Exception chart){log("CHART_FAIL "+chart);}
  }catch(Exception | LinkageError e){summary=e.toString();log("FAIL "+summary);}
  finally{
   EngineBridge.bind(null);
   try{EngineBridge.reset();}finally{active.set(false);}
   final String message=summary+(file.length()>0?"\n\nReport saved on this phone.":"");
   final boolean chartsReady=charts(a,runId)!=null;
   a.runOnUiThread(()->{if(!a.isDestroyed()){dialog.dismiss();
    AlertDialog.Builder b=new AlertDialog.Builder(a).setTitle("Test report").setMessage(message)
     .setPositiveButton("Share ZIP",(d,w)->send(a,true,runId))
     .setNegativeButton("Copy report",(d,w)->copy(a,runId));
    if(chartsReady)b.setNeutralButton("Open charts",(d,w)->openCharts(a,runId));
    b.show();}});
  }
 }
 String tags="";
 final FocusLab suite=new FocusLab(this);
 int budgets,layers,dispatchStatus,replyLimit=96;
 final java.util.BitSet layerKeys=new java.util.BitSet(80);
 int slots,subset,hits,misses;
 int budget=LabMemory.DEFAULT;
 boolean shrunk;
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
  boolean trimmed=trim.getAndSet(false);
  if(trimmed || LabMemory.pressured(mem.availMem>>20,mem.threshold>>20,mem.lowMemory)){
   log("PRESSURE available_MiB="+(mem.availMem>>20)+" threshold_MiB="+(mem.threshold>>20)+
       " low="+mem.lowMemory+" trim="+trimmed+" seq="+profile.sequence);
   stop=true;
   release("pressure");
   log("ABORT real pressure, fixed test stopped");
   throw new Pressure();
  }
 }
 long firstMs;
 int generated,decodeMs;
 void progress(String message){
  phase=message;
 }
 int poolRows,poolEntries,poolBytes,poolCap,poolEvictions;
 String poolSource="";
 String shared="on";
 String decodeRow="";
 String infer(String input)throws Exception{
  guard();
  pressureCheck();
  dispatchStatus=profile.thermal();
  layerKeys.clear();
  String request=finals!=null ? input : TrialLab.adaptive(input,dispatchStatus);
  String meta=tags+" requestedMiB="+budget+" cap="+replyLimit+" thermalStart="+dispatchStatus;
  byte[][] traceData={null};
  File stderr=new File(a.getCacheDir(),"engine-stderr.log");
  long pos=stderr.length();lastPrefix=0;poolSource="";decodeRow="";generated=decodeMs=-1;
  String[] result={""};long[] ttft={-1};
  if(!input.startsWith("[{\"lab_choice\""))log("request "+input);
  profile.sequence++;
  if(!tags.isEmpty()){
   progress(profile.stage+"\nRequest "+profile.sequence);
  }
  profile.sample("before",false);
  Trace.beginSection("LF infer "+profile.sequence);
  long start=SystemClock.elapsedRealtimeNanos();
  try{
   require(EngineBridge.tryGenerate(path,request,()->{EngineSetup.apply(a,true,replyLimit);
    try{android.system.Os.setenv("TF_LF_SLICE",sliced?"1":"0",true);android.system.Os.setenv("TF_LF_SHARED",shared,true);android.system.Os.setenv("TF_LF_BETA",finals==null?"0":"adaptive",true);android.system.Os.setenv("TF_VK_CACHE_MB",Integer.toString(budget),true);}
    catch(android.system.ErrnoException e){throw new IllegalStateException(e);}
    LabProfile.enableTiming(true);},bytes->{
    if(ttft[0]<0)ttft[0]=(SystemClock.elapsedRealtimeNanos()-start)/1000000;
    if(activeCapture!=null)activeCapture.token(bytes);
    result[0]=activeCapture==null?new String(bytes,StandardCharsets.UTF_8):activeCapture.text;
    if(result[0].startsWith("LAB "))traceData[0]=LabProfile.keys();
   }),"engine busy");
  }finally{
   long finish=SystemClock.elapsedRealtimeNanos();
   firstMs=ttft[0];
   lastMs=(finish-start)/1000000;
   Trace.endSection();
   LabProfile.enableTiming(false);
   profile.sample("after",false);
   profile.request(start,finish,meta);
   profile.memory(result[0]);
   if(result[0].startsWith("LAB "))try{profile.saveKeys(traceData[0],result[0]);}
   catch(Exception e){log("TRACE_ERROR seq="+profile.sequence+" "+e.getMessage());}
   if(result[0].startsWith("LAB "))log("seq="+profile.sequence+" wall_ms="+lastMs+meta+" "+result[0]);
   else if(result[0].startsWith("CALLO ")) log("seq="+profile.sequence+" forward_ms="+lastMs+meta);
   else log("seq="+profile.sequence+" first_callback_ms="+ttft[0]+" total_ms="+lastMs+meta+" output="+result[0]);
   if(stderr.exists())try(FileInputStream stream=new FileInputStream(stderr)){
    stream.getChannel().position(pos);
    BufferedReader r=new BufferedReader(new InputStreamReader(stream,StandardCharsets.UTF_8));
    String s;
    while((s=r.readLine())!=null){
     if(streams!=null && s.startsWith("LAB_STREAM ")){profile.nativeLine(s);streams.line(s);}
     if(hidden!=null && s.startsWith("LAB_")){
      if(s.startsWith("LAB_HIDDEN ")||s.startsWith("LAB_FRONT ")||s.startsWith("LAB_PAD ")||s.startsWith("LAB_WOUT "))profile.nativeLine(s);
      hidden.line(s);
     }
     if(s.startsWith("LAB_BLOCK ")||s.startsWith("LAB_INPUT ")||s.startsWith("LAB_ROUTER "))profile.nativeLine(s);
     if(s.startsWith("LAB_DECODE "))decodeRow=s.substring(11);
     if(s.startsWith("LAB_LAYER ")){
      layers++;profile.nativeLine(s);
      int layer=ChoiceLab.field(s,"layer"),lane=ChoiceLab.field(s,"lane");
      if(layer>=0 && layer<40 && (lane==0 || lane==1))layerKeys.set(40*lane+layer);
     }
     if(s.startsWith("VK_PREFILL_PROF ")||s.startsWith("LAB_ALLOC ")||s.startsWith("LAB_CHUNK "))profile.nativeLine(s);
     if(s.startsWith("LAB_ABORT ")||s.startsWith("LAB_YIELD ")){
      if(s.startsWith("LAB_ABORT "))abortLayer=ChoiceLab.field(s,"after_layers");
      profile.nativeLine(s);log("seq="+profile.sequence+" "+s);
     }
     if(s.startsWith("LAB_POOL ")){
      profile.nativeLine(s);
      poolSource=s.split(" ")[1].substring("source=".length());
      poolEntries=ChoiceLab.field(s,"entries");
      poolBytes=ChoiceLab.field(s,"bytes");
      poolCap=ChoiceLab.field(s,"cap");
      poolEvictions=ChoiceLab.field(s,"evictions");
      require(poolBytes>=0 && poolBytes<=poolCap,"checkpoint budget exceeded");
      poolRows++;
      log("seq="+profile.sequence+" "+s);
     }
     if(s.startsWith("LAB_ALLOC ")){
      slots=ChoiceLab.field(s,"slots"); subset=ChoiceLab.field(s,"expertSubsetKiB");
      if(finals!=null ? slots==546 && subset==546L*983052L/1024 : FocusLab.validAllocation(s,shrunk))budgets++;
     }
     if(s.startsWith("LAB_CHUNK hmx=1"))hmx++;
     if(s.startsWith("VK_CHAT_WINDOW "))log(s);
     if(s.startsWith("VK_CHAT_DONE ")){
      hits=ChoiceLab.field(s,"hits"); misses=ChoiceLab.field(s,"misses");
      generated=ChoiceLab.field(s,"generated");
      decodeMs=ChoiceLab.field(s,"decode_ms");
     }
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
