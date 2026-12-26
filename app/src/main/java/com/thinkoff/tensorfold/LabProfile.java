package com.thinkoff.tensorfold;

import android.app.Activity;
import android.content.Intent;
import android.content.IntentFilter;
import android.app.ActivityManager;
import android.os.Build;
import android.os.Debug;
import android.os.PowerManager;
import android.os.SystemClock;
import android.system.Os;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.json.JSONObject;

/** Per-run counters only. No raw logcat, file names from maps, or MCP payloads. */
final class LabProfile {
    private final Activity activity;
    private final File dir;
    private final File events;
    final String runId;
    int valid, decisions; long references;
    String stage = "initial";
    volatile String conditions = "";
    int sequence;
    int maximumPss;
    long lowestAvailable = Long.MAX_VALUE;
    long maxCheckpointKiB;
    long maxPrefixKiB;
    String lastAllocation;
    String pgo = "Lab5 trained Vulkan + HMX";

    LabProfile(Activity a, String runId) {
        activity = a;
        this.runId = runId;
        dir = new File(a.getNoBackupFilesDir(),PhoneLab.dirName(runId));
        events = new File(dir,"counters.jsonl");
    }

    static native void arm();
    static native int layer();
    static native long offer(byte[] request);
    static native byte[] poll(long ticket);
    static native void withdraw(long ticket);
    static native byte[] keys();
    static native long shrinkExperts();

    void start() throws IOException {
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("profile directory");
        for (String name : new String[]{"requests.jsonl","counters.jsonl","prefill.txt","experts.bin"})
            Files.deleteIfExists(new File(dir,name).toPath());
        System.loadLibrary("tensorfold_vulkan");
    }

    static void frame(DataOutputStream out,int seq,byte[] data,int count,int misses)throws IOException {
        if(data==null || data.length!=count*2 || count<=0 || count>32768)throw new IOException("missing or truncated keys");
        int actual=0;
        for(int i=1;i<data.length;i+=2){
            if((data[i]&127)>=41)throw new IOException("invalid layer");
            if(data[i]<0)actual++;
        }
        if(actual!=misses)throw new IOException("expert misses "+actual+" expected "+misses);
        java.util.zip.CRC32 crc=new java.util.zip.CRC32();
        crc.update(data);
        out.writeInt(0x4c464b36);out.writeInt(seq);out.writeInt(count);out.writeInt((int)crc.getValue());
        out.write(data);
    }
    void saveKeys(byte[] data,String line)throws IOException{
        decisions++;
        int count=ChoiceLab.field(line,"refs");
        try(DataOutputStream out=new DataOutputStream(new FileOutputStream(new File(dir,"experts.bin"),true))){
            frame(out,sequence,data,count,ChoiceLab.field(line,"misses"));
        }
        valid++;references+=count;
    }
    int thermal(){
        return Build.VERSION.SDK_INT>=29?activity.getSystemService(PowerManager.class).getCurrentThermalStatus():-1;
    }

    int batteryTemperature(){
        try {
            Intent b=activity.registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            return b==null?-999:b.getIntExtra("temperature",-999);
        } catch(Exception e){ return -999; }
    }
    private static final String[] THERMAL={"normal","light","moderate","severe","critical","emergency","shutdown"};
    private void updateConditions(JSONObject sample){
        int t=sample.optInt("thermal",-1),temp=sample.optInt("batteryDeciC",-999);
        long free=sample.optLong("MemAvailable",-1);
        conditions=(free>=0?" · "+(free/1024)+" MiB available":"")
                +(t>=0 && t<THERMAL.length?"\nThermal status "+THERMAL[t]:"")
                +(temp!=-999?" · Battery "+temp/10.0+" °C":"");
    }

    static void enableTiming(boolean on) {
        try {
            if (on) Os.setenv("TF_VK_PROFILE","1",true);
            else Os.unsetenv("TF_VK_PROFILE");
        } catch (Exception ignored) {}
    }

    void phase(String title) { stage=title; }

    static String line(String path) throws IOException {
        try(BufferedReader in = new BufferedReader(new FileReader(path))) { return in.readLine(); }
    }

    static long[] faults(String stat) {
        String[] f=stat.substring(stat.lastIndexOf(')')+2).trim().split("\\s+");
        return new long[]{Long.parseLong(f[7]), Long.parseLong(f[9])};
    }

    static void counters(JSONObject j,String path,String keys) {
        try(BufferedReader in=new BufferedReader(new FileReader(path))) {
            String s;
            while((s=in.readLine())!=null){
                int split=s.indexOf(':');
                if(split<=0 || !s.substring(0,split).matches(keys)) continue;
                String value=s.substring(split+1).trim();
                j.put(s.substring(0,split),Long.parseLong(value.split("\\s+")[0]));
            }
        } catch(Exception ignored) {}
    }

    // Expensive memory accounting only at phase boundaries, outside measured latency.
    void sample(String point, boolean full) {
        try {
            JSONObject j = new JSONObject().put("boot_ns",SystemClock.elapsedRealtimeNanos())
                .put("point",point).put("phase",stage).put("seq",sequence)
                .put("cpu_ms",android.os.Process.getElapsedCpuTime())
                .put("thread_cpu_ns",Debug.threadCpuTimeNanos())
                .put("native_heap_KiB",Debug.getNativeHeapAllocatedSize()/1024)
                .put("java_heap_KiB",(Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory())/1024);
            try {
                long[] fault=faults(line("/proc/self/stat"));
                j.put("minor_faults",fault[0]).put("major_faults",fault[1]);
            } catch(Exception ignored) {}
            counters(j,"/proc/self/status","VmRSS|VmHWM|VmSwap|RssAnon|RssFile|RssShmem|Threads");
            counters(j,"/proc/self/io","read_bytes|write_bytes|rchar|wchar");
            if(Build.VERSION.SDK_INT>=29) j.put("thermal",activity.getSystemService(PowerManager.class).getCurrentThermalStatus());
            counters(j,"/proc/meminfo","MemAvailable|SwapFree");
            if(full || point.equals("before")){
                try{
                    android.content.Intent b=activity.registerReceiver(null,new android.content.IntentFilter(android.content.Intent.ACTION_BATTERY_CHANGED));
                    if(b!=null)j.put("batteryDeciC",b.getIntExtra("temperature",-999)).put("plugged",b.getIntExtra("plugged",-1)).put("batteryLevel",b.getIntExtra("level",-1));
                }catch(Exception ignored){}
            }
            if(full){
                ActivityManager.MemoryInfo mem=new ActivityManager.MemoryInfo();
                activity.getSystemService(ActivityManager.class).getMemoryInfo(mem);
                Debug.MemoryInfo app=new Debug.MemoryInfo();
                Debug.getMemoryInfo(app);
                maximumPss=Math.max(maximumPss,app.getTotalPss());
                lowestAvailable=Math.min(lowestAvailable,mem.availMem>>20);
                j.put("pss_KiB",app.getTotalPss()).put("private_dirty_KiB",app.getTotalPrivateDirty())
                 .put("available_MiB",mem.availMem>>20).put("low_threshold_MiB",mem.threshold>>20)
                 .put("low_memory",mem.lowMemory).put("memstats",new JSONObject(app.getMemoryStats()));
                
                counters(j,"/proc/meminfo","MemAvailable|SwapTotal|SwapFree|Cached|Dirty");
            }
            if(full || point.equals("before") || point.equals("thermal_pause"))updateConditions(j);
            append(events,j.toString());
        } catch(Exception ignored) {}
    }

    private long peakShared,peakDecision,peakTemporary;
    void nativeLine(String line) {
        if(line.startsWith("LAB_POOL ")){
            long shared=ChoiceLab.field(line,"bytes"), decision=ChoiceLab.field(line,"decisions"),
                    temporary=ChoiceLab.field(line,"temporary");
            peakShared=Math.max(peakShared,shared);
            peakDecision=Math.max(peakDecision,decision);
            peakTemporary=Math.max(peakTemporary,temporary);
            maxCheckpointKiB=Math.max(maxCheckpointKiB,(shared+decision+temporary+1023)/1024);
        }
        if (line.startsWith("LAB_ALLOC ")) {
            lastAllocation=line;
            int reserved=ChoiceLab.field(line,"prefixReservedKiB");
            maxPrefixKiB=Math.max(maxPrefixKiB,reserved);
            maxCheckpointKiB=Math.max(maxCheckpointKiB,(long)reserved+currentChatKiB);
        }
        try { append(new File(dir,"prefill.txt"),"seq="+sequence+" "+line); } catch(IOException ignored) {}
    }

    private int currentChatKiB;
    void memory(String result) {
        currentChatKiB=0;
        if (!result.startsWith("LAB ")) return;
        try {
            currentChatKiB=ChoiceLab.field(result,"tempChatKiB");
            maxPrefixKiB=Math.max(maxPrefixKiB,ChoiceLab.field(result,"prefixReservedKiB"));
            maxCheckpointKiB=Math.max(maxCheckpointKiB,(long)ChoiceLab.field(result,"prefixReservedKiB")+ChoiceLab.field(result,"tempChatKiB"));
        } catch(RuntimeException ignored) {}
    }

    String summary() {
        return "Profile: max_sampled_PSS_MiB="+(maximumPss/1024)+" min_available_MiB="+
            (lowestAvailable==Long.MAX_VALUE?-1:lowestAvailable)+" peak_checkpoint_buffers_KiB="+maxCheckpointKiB+
            " peak_shared_bytes="+peakShared+" peak_decision_bytes="+peakDecision+
            " peak_temporary_bytes="+peakTemporary+" max_prefix_reserved_KiB="+maxPrefixKiB+" C_PGO="+pgo+" binary="+valid+"/"+decisions+" refs="+references;
    }

    private static void append(File f,String line)throws IOException{
        try(FileOutputStream out=new FileOutputStream(f,true)){out.write((line+"\n").getBytes(StandardCharsets.UTF_8));}
    }
    // Complete events use device boot time in microseconds. No input text.
    void request(long start,long end,String tags){
        try{
            JSONObject event=new JSONObject().put("ph","X").put("pid",1).put("tid",1)
                .put("name","LF "+sequence+" "+stage).put("ts",start/1000)
                .put("dur",(end-start)/1000).put("args",new JSONObject()
                    .put("sequence",sequence).put("trial",tags));
            append(new File(dir,"requests.jsonl"),event.toString());
        }catch(Exception ignored){}
    }
    static void zip(Activity a, File out, String runId)throws IOException {
        File base=new File(a.getNoBackupFilesDir(),PhoneLab.dirName(runId));
        try(ZipOutputStream z=new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(out)))){
            File trace=new File(base,"requests.jsonl");
            if(trace.isFile()){
                z.putNextEntry(new ZipEntry("requests.trace.json"));
                z.write('[');
                boolean first=true;
                try(BufferedReader in=new BufferedReader(new FileReader(trace))){
                    String line;
                    while((line=in.readLine())!=null){
                        if(!line.endsWith("}"))continue;
                        if(!first)z.write(',');
                        first=false;
                        z.write(line.getBytes(StandardCharsets.UTF_8));
                    }
                }
                z.write(']');
                z.closeEntry();
            }
            for(String name:new String[]{"lab.txt","counters.jsonl","prefill.txt","experts.bin"}){
                File f=name.equals("lab.txt")?PhoneLab.last(a,runId):new File(base,name);
                if(!f.isFile())continue;
                z.putNextEntry(new ZipEntry(name));
                Files.copy(f.toPath(),z);z.closeEntry();
            }
            File chart=PhoneLab.charts(a,runId);
            if(chart!=null){
                z.putNextEntry(new ZipEntry("performance.html"));
                Files.copy(chart.toPath(),z);z.closeEntry();
            }
        }
    }
}
