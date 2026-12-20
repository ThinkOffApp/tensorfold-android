package com.thinkoff.tensorfold;

import java.io.*;
import java.util.*;
import java.util.zip.*;
import org.json.*;

/** Host test for the real FocusLab runner. No model inference or hardware. */
public class Sim11 {
    public static void main(String[] args)throws Exception {
        PhoneLab lab=new PhoneLab();
        lab.log("LF lab v13 synthetic");
        new FocusLab(lab).run();
        lab.log("Structural failures: 0");
        lab.log("Engine initializations: 1");
        try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(args[0]))){
            entry(out,"lab.txt",lab.log.toString().getBytes());
            entry(out,"prefill.txt",lab.nativeLog.toString().getBytes());
            entry(out,"counters.jsonl",lab.counters.toString().getBytes());
            entry(out,"experts.bin",lab.trace.toByteArray());
        }
    }
    static void entry(ZipOutputStream out,String name,byte[] data)throws Exception {
        out.putNextEntry(new ZipEntry(name));
        out.write(data);
        out.closeEntry();
    }
}
class EngineBridge {
    static boolean trimmed;
    static long trimExpertsForLab(){
        if(trimmed)return 0;
        trimmed=true;
        return 819L<<20;
    }
}
class McpLab {
    static void test(PhoneLab lab,boolean live){}
    static JSONObject msg(String role,String text)throws Exception {
        return new JSONObject().put("role",role).put("content",text);
    }
}
class PhoneLab {
    int layers,loads=1,hmx,budgets,fallbacks,replyLimit=96,lastPrefix=40,controlReuse=40;
    long lastMs=1;
    String baseline="43",tags="";
    BitSet layerKeys=new BitSet();
    boolean shrunk;
    final StringBuilder log=new StringBuilder(),nativeLog=new StringBuilder(),counters=new StringBuilder();
    final ByteArrayOutputStream trace=new ByteArrayOutputStream();
    class Profile {
        int sequence,valid,decisions;
        String lastAllocation;
        void sample(String point,boolean full){
            counters.append("{\"point\":\""+point+"\",\"seq\":"+sequence+"}\n");
        }
    }
    Profile profile=new Profile();
    interface Check {void run()throws Exception;}
    void check(String title,Check f){
        try{f.run();}catch(Exception e){throw new AssertionError(title,e);}
    }
    static void require(boolean b,String message)throws IOException{if(!b)throw new IOException(message);}
    void log(String line){log.append(line).append('\n');}
    void guard(){}
    void pressureCheck(){}
    String chat(){return "42";}
    String continued(){return baseline;}
    int generated=512,decodeMs=50000,firstMs=1000,dispatchStatus=0;
    String infer(String input)throws Exception {
        if(tags.isEmpty() && input.contains("science article")){profile.sequence++;budgets++;lastMs=51000;return "article";}
        if(tags.isEmpty())return input.contains("multiply")?"100":"42";
        int n=++profile.sequence;
        profile.sample("before",false);
        profile.sample("after",false);
        profile.valid++;
        profile.decisions++;
        budgets++;
        Map<String,Integer> m=new HashMap<>();
        for(String t:tags.trim().split(" ")){
            String[] pair=t.split("=");
            m.put(pair[0],Integer.parseInt(pair[1]));
        }
        int k=m.get("kind"),i=m.getOrDefault("id",7),f=m.getOrDefault("format",0),r=m.getOrDefault("rotation",0);
        JSONObject input0=new JSONArray(TrialLab.adaptive(input,0)).getJSONObject(0);
        int cut=input0.getInt("cut"),threshold=input0.getInt("threshold"),v=input0.getInt("variant");
        if(k==6)i=0;
        if(k==6||k==7)f=2;
        if(k==8)f=1;
        int length=k<3||k>=6?FocusLab.LENGTH[i]+new int[]{0,64,12}[f]:TrialLab.LENGTH[i];
        int label=k<3||k>=6?(RouteSuite.expected(i)+3-r)%3:2;
        String prefix="seq="+n+" ";
        int slots=shrunk?1092:2184;
        profile.lastAllocation="LAB_ALLOC budgetMiB=2048 slots="+slots+" vkKiB="+(4000000-(shrunk?838656:0))+
                " expertSubsetKiB="+(shrunk?1258009:2096665);
        nativeLog.append(prefix+profile.lastAllocation+"\n");
        layerKeys.clear();
        if(k==4){
            for(int l=0;l<40;l++)for(int lane=0;lane<(i==7?2:1);lane++){
                layers++;
                layerKeys.set(40*lane+l);
                nativeLog.append(prefix+"LAB_LAYER layer="+l+" lane="+lane+" hidden=f mixed=e logits=d picks=c members="+v+
                        " gap=0.01 floor=-2 e97=-1\n");
            }
        }
        int use=length>=threshold?1:0;
        hmx+=use;
        int mode=input0.optInt("trialIO",0);
        boolean verify=input0.optBoolean("verifyRoute",false);
        boolean uncertain=f==2 && i==17 && (k==1||k==2);
        String result="LAB "+(uncertain?"0.70 0.25 0.05":new String[]{"1 0 0","0 1 0","0 0 1"}[label])+" mass=1 reuse="+cut+" suffix="+length+
            " variant="+v+" direct="+v+" slots="+slots+" hmx="+use+" gpuForced="+(1-use)+" threshold="+threshold+
            " pad="+(length%2*v)+" top="+(32+label)+" savedChat=40 refs=1 hits=0 misses=1 depth=0 replay=0"+
            " ioMode="+mode+" ioCap="+((mode&4)==0?8:6)+" vectored="+(mode&1)+" retried=0 questionKiB=64000 verification="+(verify?1:0)+
            " uniqueCredit=0 fallback=0 merged=0 overlap=0";
        log(prefix+"wall_ms=1"+tags+" requestedMiB=2048 thermalStart=0 "+result);
        DataOutputStream bin=new DataOutputStream(trace);
        byte[] data={1,(byte)128};
        CRC32 crc=new CRC32();crc.update(data);
        bin.writeInt(0x4c464b36);bin.writeInt(n);bin.writeInt(1);bin.writeInt((int)crc.getValue());bin.write(data);
        return result;
    }
}
