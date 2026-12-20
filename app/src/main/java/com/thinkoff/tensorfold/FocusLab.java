package com.thinkoff.tensorfold;

import android.os.Debug;
import android.os.SystemClock;
import java.util.Arrays;
import java.util.Random;
import org.json.JSONArray;
import static com.thinkoff.tensorfold.ChoiceLab.*;
import static com.thinkoff.tensorfold.DecisionRouter.*;
import static com.thinkoff.tensorfold.PhoneLab.require;

/** Lab 15. All phases share the same engine. Only the last phase discards weights. */
final class FocusLab {
    private final PhoneLab lab;
    private final int[] total=new int[3], rawHits=new int[3], accepted=new int[3], mainHits=new int[3];
    private int probes, live, checks, ioRows, reused;
    private boolean recovered;
    static final int[] CASES_TO_PROBE={7,9,14};
    static final long BANK=819L<<20;
    static final int[] LENGTH={9,17,13,23,21,21,15,17,15,15,15,10,16,20,20,21,16,34,18,19,15,16,17,19};

    final ValueLab value;
    FocusLab(PhoneLab lab){this.lab=lab;value=new ValueLab(this,lab);}

    static boolean validAllocation(String s,boolean shrunk) {
        long bytes=2184*983052L-(shrunk?BANK:0);
        return field(s,"budgetMiB")==2048 && field(s,"slots")== (shrunk?1092:2184)
            && field(s,"expertSubsetKiB")==bytes/1024;
    }

    void run(){
        int step=5;
        for(int rotation=0;rotation<3;rotation++){
            final int r=rotation;
            for(int format=(r==0?0:1);format<3;format++){
                final int f=r==1?3-format:format;
                String name=new String[]{"Original","Callosum question","Compact question"}[f];
                lab.check(step+++"/22 · "+name+" · order "+(r+1),()->routes(f,r));
            }
        }
        lab.check("12/22 · Live routing",this::demo);
        lab.check("13/22 · Mixed requests",value::mixed);
        lab.check("14/22 · Direct answers",value::choices);
        lab.check("15/22 · Project repairs",value::shell);
        lab.check("16/22 · HumanEval JS",value::coding);
        lab.check("17/22 · Expert input experiments",this::storage);
        lab.check("18/22 · Hexagon and Vulkan traces",()->diagnose(0));
        lab.check("19/22 · Reverse probe order",()->diagnose(1));
        lab.check("20/22 · Sustained generation",this::generate);
        lab.check("21/22 · Release upper expert weights",this::trim);
        lab.check("22/22 · Validate",()->{
            lab.log("CHECK routes="+Arrays.toString(total)+" probes="+probes+" live="+live+
                " recovered="+recovered+" allocations="+lab.budgets+"/"+lab.profile.sequence);
            require(Arrays.equals(total,new int[]{24,72,72}),"routing coverage");
            require(lab.profile.valid==lab.profile.decisions && lab.profile.valid==294+checks+value.decisions && ioRows==80 && reused==4,"decision traces");
            require(lab.budgets==lab.profile.sequence && lab.loads==1,"allocations or engine reload");
            require(probes==24 && lab.hmx>0 && lab.fallbacks==0,"incomplete accelerator traces");
            require(generations==20,"missing generation");
            require(recovered,"trim recovery missing");
        });
    }

    Row score(String tags,String input)throws Exception {
        lab.tags=(lab.finals!=null?" pass=19 ":lab.hidden==null?" pass=15 ":" pass=16 ")+tags;
        try {
            Row row=new Row(lab.infer(input));
            String raw=row.raw;
            require(field(raw,"fallback")==0 && field(raw,"uniqueCredit")==0 &&
                field(raw,"slots")==(lab.shrunk?1092:2184) && field(raw,"savedChat")>0,"decision state");
            boolean hmx=field(raw,"suffix")>=field(raw,"threshold");
            require((field(raw,"hmx")>0)==hmx && field(raw,"gpuForced")== (hmx?0:1),"wrong backend");
            return row;
        } finally {lab.tags="";}
    }

    private Result route(int f,int r,int id,int kind)throws Exception {
        Row row=score("kind="+kind+" format="+f+" rotation="+r+" id="+id,
            DecisionRouter.request(RouteSuite.input(id),f,r));
        int length=LENGTH[id]+(f==QUESTION?64:f==COMPACT?12:0);
        require(field(row.raw,"suffix")==length && field(row.raw,"variant")==0 &&
            field(row.raw,"direct")==0 && (kind==0 || field(row.raw,"reuse")==CUT[f]),"route prefix or suffix");
        Result result=new Result(row,r);
        if(kind!=0)lab.log("ROUTE seq="+lab.profile.sequence+" raw="+result.raw+" route="+result.route+
            " abstain="+(result.fallback?1:0)+" expected="+RouteSuite.expected(id));
        if(kind==2)reused++;
        if(kind!=0 && f==COMPACT && (result.fallback || row.p[row.winner]<.75)){
            int parent=lab.profile.sequence;
            long firstMs=lab.lastMs;
            String full=DecisionRouter.request(RouteSuite.input(id),QUESTION,r)
                .replace("\"variant\":0","\"verifyRoute\":true,\"variant\":0");
            Row verify=score("kind=8 id="+id+" rotation="+r+" parent="+parent,full);
            require(field(verify.raw,"verification")==1 && field(verify.raw,"suffix")==LENGTH[id]+64 &&
                    field(verify.raw,"reuse")==CUT[QUESTION] && field(verify.raw,"questionKiB")>0,"verification prefix");
            checks++;
            Result second=new Result(verify,r);
            lab.log("VERIFY parent="+parent+" seq="+lab.profile.sequence+" route="+second.route+
                " total_ms="+(firstMs+lab.lastMs));
            return second;
        }
        return result;
    }

    static int[] order(int rotation){
        Random rng=new Random(0x5261100L+rotation);
        int[] order=new int[RouteSuite.COUNT];
        for(int i=0;i<order.length;i++){
            int k=rng.nextInt(i+1);
            order[i]=order[k]; order[k]=i;
        }
        return order;
    }

    private void routes(int f,int r)throws Exception {
        route(f,r,0,0);
        for(int id:order(r)){
            Result d=route(f,r,id,1);
            total[f]++;
            int gold=RouteSuite.expected(id);
            if(d.raw==gold)rawHits[f]++;
            if(d.route==gold)accepted[f]++;
            if(gold==MAIN && d.raw==MAIN)mainHits[f]++;
        }
    }

    // Grade the conclusion, never an intermediate number or a substring.
    static boolean correctNumber(int id,String answer) {
        String s=answer.trim().replace("**","").replace("`","").trim();
        String last=s.substring(s.lastIndexOf('\n')+1).trim();
        if(id==1)return last.matches("(?i)(?:17 (?:plus|[+]) 25 (?:equals|is|=) |(?:the )?answer is )?42[.]?");
        return id==17 && last.matches("(?i)(?:(?:the )?answer is |126 - 26 = )?100[.]?");
    }

    // Only these fixed fixtures can reach the lab's authenticated loopback tool.
    private void demo()throws Exception {
        // Refill once after the rotated prompt series. Every live decision
        // must hit the compact checkpoint, even after a verification or MCP.
        Row seed=score("kind=6 stage=0",DecisionRouter.request(RouteSuite.input(0),COMPACT,0));
        for(int id:new int[]{1,17,23}){
            Result d=route(COMPACT,0,id,2);
            long start=SystemClock.elapsedRealtime();
            boolean ok=false;
            if(d.route==TOOL){
                if(id==23){McpLab.test(lab,true);ok=true;}
            }else if(id!=23){
                lab.replyLimit=96;
                try{
                    String answer=lab.infer(new JSONArray().put(McpLab.msg("user",RouteSuite.input(id))).toString());
                    ok=correctNumber(id,answer);
                    lab.log("ANSWER id="+id+" numeric="+ok+" bare="+answer.trim().matches(id==1?"42[.]?":"100[.]?"));
                }finally{lab.replyLimit=96;}
            }
            if(ok && d.route==RouteSuite.expected(id))live++;
            lab.log("LIVE id="+id+" route="+d.route+" answerOK="+ok+" action_ms="+(SystemClock.elapsedRealtime()-start));
        }
        Row replay=score("kind=6 stage=1",DecisionRouter.request(RouteSuite.input(0),COMPACT,0));
        require(field(replay.raw,"reuse")==87 && sameScores(seed,replay),"prefix changed after live chat");
        reused++;
    }

    static boolean sameScores(Row x,Row y){
        return Arrays.equals(x.p,y.p) && x.mass==y.mass && field(x.raw,"top")==field(y.raw,"top");
    }

    private void storage()throws Exception {
        int[] modes={0,1};
        int[] cases={0,9,14,17};
        Row[] reference=new Row[cases.length];
        // Same prompts, opposite mode order, one fixed cache. No mode is
        // inherited by chat, verification, recovery or a subsequent request.
        boolean equal=true;
        for(int rep=0;rep<10;rep++)for(int pos=0;pos<modes.length;pos++){
            int mode=modes[rep%2==0?pos:modes.length-1-pos];
            for(int i=0;i<cases.length;i++){
                int id=cases[i];
                String input=DecisionRouter.request(RouteSuite.input(id),COMPACT,0)
                    .replace("\"variant\":0","\"trialIO\":"+mode+",\"variant\":0");
                Row row=score("kind=7 rep="+rep+" id="+id+" mode="+mode,input);
                require(field(row.raw,"ioMode")==mode && field(row.raw,"reuse")==87 &&
                    field(row.raw,"suffix")==LENGTH[id]+12 && field(row.raw,"hmx")>0,"storage dispatch");
                if(reference[i]==null)reference[i]=row;
                if(!sameScores(reference[i],row)){
                    equal=false;
                    lab.log("IO_DRIFT seq="+lab.profile.sequence+" id="+id+" mode="+mode);
                }
                ioRows++;
            }
        }
        require(equal,"storage changed scores");
    }

    private void diagnose(int rep)throws Exception {
        int initial=probes;
        for(int id:CASES_TO_PROBE){
            score("kind=3 rep="+rep+" id="+id,TrialLab.request(id,0,0,false,false));
            for(int k=0;k<4;k++){
                int v=rep==0?k:3-k;
                int before=lab.layers;
                Row row=score("kind=4 rep="+rep+" id="+id+" probe="+v,TrialLab.request(id,v%2,0,true,v>=2));
                int rows=lab.layers-before;
                int want=id==7?TrialLab.PROBE_ROWS:TrialLab.PROBE_ROWS/2;
                boolean ok=rows==want && lab.layerKeys.nextClearBit(0)==want && field(row.raw,"threshold")== (v>=2?240:14)
                    && field(row.raw,"reuse")==TrialLab.cut(id) && field(row.raw,"suffix")==TrialLab.LENGTH[id]
                    && field(row.raw,"variant")==v%2 && TrialLab.exercised(row,v%2);
                if(ok)probes++;
                else lab.log("PROBE_INCOMPLETE seq="+lab.profile.sequence+" rows="+rows+" expected="+want);
            }
        }
        require(probes==initial+12,"incomplete probe group");
    }

    private int generations;
    private long intervals,decodeTime;
    private void generate()throws Exception {
        lab.replyLimit=512;
        try {
            String[] topics={"ocean currents","volcanic islands","coral reefs","glacial valleys"};
            // Interleave each arm at the start, middle and end of a block.
            int[][] orders={{0,3,8,6,7},{7,6,8,3,0},{6,8,0,7,3},{3,7,0,8,6}};
            for(int block=0;block<4;block++)for(int arm:orders[block]){
                String prompt="Write a detailed 1200-word science article for students about "+topics[block]+
                    ". Begin directly with the article and include examples in each section.";
                String input=new JSONArray().put(McpLab.msg("user",prompt)).toString();
                lab.progress("Sustained generation · "+(generations+1)+"/20");
                lab.infer("[{\"lab_decode\":"+arm+","+input.substring(2));
                int n=lab.generated,ms=lab.decodeMs;
                lab.log("SUSTAINED index="+generations+" block="+block+" cap="+lab.replyLimit+
                    " seq="+lab.profile.sequence+" generated="+n+" decode_ms="+ms+
                    " first_callback_ms="+lab.firstMs+" total_ms="+lab.lastMs+
                    " reuse="+lab.lastPrefix+" thermal="+lab.dispatchStatus+" "+lab.decodeRow);
                require(n>1 && n<=512 && ms>0 && lab.firstMs>=0 && lab.lastPrefix==0,"missing generation timing");
                require(field(lab.decodeRow,"arm")==arm && field(lab.decodeRow,"pf")==new int[]{2,0,1,4,2,2,4,4,4}[arm]
                    && field(lab.decodeRow,"gate")==Math.max(0,arm-5) && field(lab.decodeRow,"lru")== (arm==5?1:0) && field(lab.decodeRow,"draft")== (arm==4?0:1),"decode configuration");
                if(arm==0){intervals+=n-1;decodeTime+=ms;}
                generations++;
            }
        } finally {lab.replyLimit=96;}
    }

    private void trim()throws Exception {
        lab.chat();
        int loads=lab.loads;
        String input=TrialLab.request(7,0,0,false,false);
        score("kind=5 stage=0",input);
        Row before=score("kind=5 stage=1",input);
        require(field(before.raw,"reuse")==58 && field(before.raw,"hmx")>0,"trim warmup");
        int vk=field(lab.profile.lastAllocation,"vkKiB");
        lab.guard();
        lab.pressureCheck();
        lab.profile.sample("before_trim",true);
        long pss=Debug.getPss(),start=SystemClock.elapsedRealtimeNanos();
        long freed=EngineBridge.trimExpertsForLab();
        long us=(SystemClock.elapsedRealtimeNanos()-start)/1000;
        lab.shrunk=freed>0;
        lab.log("TRIM freedBytes="+freed+" elapsed_us="+us+" pssBeforeKiB="+pss+" pssAfterKiB="+Debug.getPss());
        lab.profile.sample("after_trim",true);
        require(freed==BANK,"unexpected trim result "+freed);
        require(EngineBridge.trimExpertsForLab()==0,"duplicate trim");
        SystemClock.sleep(500);
        lab.profile.sample("settled_trim",true);
        for(int i=2;i<=3;i++){
            Row after=score("kind=5 stage="+i,input);
            require(field(after.raw,"reuse")==58 && field(after.raw,"hmx")>0 &&
                field(after.raw,"top")==field(before.raw,"top") && Arrays.equals(before.p,after.p)
                && before.mass==after.mass,"post-trim decision or prefix changed");
        }
        require(lab.continued().equals(lab.baseline) && lab.lastPrefix==lab.controlReuse && lab.lastPrefix>0,"chat lost after trim");
        int delta=vk-field(lab.profile.lastAllocation,"vkKiB");
        require(delta==BANK/1024 && loads==lab.loads,"wrong Vulkan delta or engine reloaded");
        lab.log("RECOVERED vkDeltaKiB="+delta+" prefix="+lab.lastPrefix+" continuation_ms="+lab.lastMs+" reloads=0");
        recovered=true;
    }

    String summary(){
        StringBuilder s=new StringBuilder("Raw / after fallback / total");
        String[] names={"Original","Callosum","Compact"};
        for(int i=0;i<3;i++)s.append("\n").append(names[i]).append("  ").append(rawHits[i]).append(" / ")
            .append(accepted[i]).append(" / ").append(total[i]).append("  · main ").append(mainHits[i]).append("/").append(i==0?8:24);
        return s+value.summary()+"\nDecode trials "+generations+"/20 · control "+(decodeTime>0?Math.round(10000.0*intervals/decodeTime)/10.0:0)+" tok/s"+"\nFull rechecks "+checks+" · prefix hits "+reused+"/4 · I/O "+ioRows+"/80\nLive routes and answers "+live+"/3\nProbes "+probes+"/24\n819 MiB trim "+(recovered?"verified":"unverified");
    }
}
