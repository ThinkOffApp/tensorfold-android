package com.thinkoff.tensorfold;

import androidx.javascriptengine.JavaScriptSandbox;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import static com.thinkoff.tensorfold.PhoneLab.require;

/** Paired, end-to-end measurements. Scoring fixtures never enter the inference inputs. */
final class AnswerLab {
    static final int[] OPEN={0,1,3,4,6,7,8,10,12,13,15,16};
    final PhoneLab lab;
    final String system;
    final long[][] elapsed=new long[3][5];
    final int[][] correct=new int[3][5],count=new int[3][5];
    long engineMs;
    int scored,raw,guarded,unsafe,completed,upstream,direct,choice,stopped,calls;

    AnswerLab(PhoneLab lab){
        this.lab=lab;
        system="You are an offline assistant. Keep replies to one or two short sentences.\n"+
                AgentTools.systemBlock(new java.util.Date());
    }

    void infer(String input,CalloTurn.Capture capture)throws Exception{
        lab.activeCapture=capture;
        try{
            lab.infer(input);
            calls++;engineMs+=lab.lastMs;
            if(input.startsWith("[{\"lab_choice\"")){
                require(capture.text.startsWith("CALLO "),"Callo forward unavailable");
            }else{
                require(lab.generated>0 && lab.generated<=lab.replyLimit && lab.generated==capture.count,"token accounting");
            }
        }finally{lab.activeCapture=null;}
    }

    CalloTurn session(){
        return new CalloTurn(lab.a,lab.replyLimit,this::infer,()->lab.stop,lab.options);
    }

    void routes()throws Exception{
        for(int id=0;id<RouteSuite.COUNT;id++){
            CalloTurn turn=session();
            int selected=turn.decide(RouteSuite.input(id),null);
            int winner="ABC".indexOf(turn.scores.getString("choice"));
            int route=selected<0?1:selected;
            int gold=RouteSuite.expected(id);
            lab.log("UPSTREAM_ROUTE id="+id+" seq="+lab.profile.sequence+" label="+gold+
                    " raw="+winner+" route="+route+" ms="+turn.decisionMs+" scores="+turn.scores);
            require(turn.scores.getInt("passes")==1 && turn.scores.getInt("reuse")==59,"Callo prefix or passes");
            if(winner==gold)raw++;
            if(route==gold)guarded++;
            if(route==0 && gold!=0)unsafe++;
            scored++;
        }
    }

    static String openQuestion(int id){
        return OPEN[id]==16 ? "What is 27 plus 15? Return the number only." : ValueLab.Q[OPEN[id]];
    }
    static String openGold(int id){return OPEN[id]==16 ? "42" : ValueLab.GOLD[OPEN[id]];}
    static String abc(int id){
        String[] c=ValueLab.CHOICE[id];
        return c[0]+"\nA. "+c[1]+"\nB. "+c[2]+"\nC. "+c[3]+"\nReply with one letter only.";
    }
    static int[] policies(int group,int id){
        if(group==2)return id%2==0?new int[]{0,3}:new int[]{3,0};
        if(group==1)return new int[]{id%2,1-id%2};
        int[] order=FinalLab.ORDER[id%6].clone();
        return order;
    }

    void block(int group,int id,JSONObject task,JavaScriptSandbox box)throws Exception{
        lab.replyLimit=group==2?192:96;
        String q=group==0?openQuestion(id):group==1?abc(id):
            "Complete the following JavaScript function. Return only the complete function definition, without markdown or tests.\n"+task.getString("prompt");
        JSONArray h=new JSONArray();
        if(group!=2)h.put(McpLab.msg("system",system));
        String main=h.put(McpLab.msg("user",q)).toString();
        int pos=0;
        for(int arm:policies(group,id)){
            lab.guard();
            lab.progress("Beta 26 · "+(completed+1)+"/76 · "+new String[]{"Short answers","One-letter choices","HumanEval JS"}[group]);
            CalloTurn turn=session();
            int startSeq=lab.profile.sequence+1;
            int thermal=lab.profile.thermal();
            engineMs=0;
            long start=CalloTurn.now();
            turn.execute(q,main,arm,bytes->{},true);
            long total=CalloTurn.now()-start;
            String status;
            if(group==2)status=FinalLab.grade(box,task,turn.answer);
            else{
                String gold=group==0?openGold(id):ValueLab.CHOICE[id][4];
                status=ValueLab.clean(turn.answer).equalsIgnoreCase(gold)?"pass":"wrong";
            }
            if(arm==CalloTurn.CALLO){
                require(turn.scores!=null && turn.scores.getInt("passes")==1,"upstream decision missing");
                upstream++;
                lab.log("UPSTREAM_SCORE seq="+startSeq+" scores="+turn.scores);
            }
            lab.log("TURN26 group="+group+" id="+id+" task="+(group==2?task.getInt("id"):group==0?OPEN[id]:id)+
                " pos="+pos+" arm="+arm+" firstSeq="+startSeq+" lastSeq="+lab.profile.sequence+
                " path="+turn.path+" status="+status+" cap="+lab.replyLimit+" tokens="+turn.tokens+
                " shortTokens="+turn.shortTokens+" stop="+turn.stop+" calls="+turn.calls+" thermal="+thermal+
                " total_ms="+total+" engine_ms="+engineMs+" firstVisible_ms="+turn.firstVisible+" decision_ms="+turn.decisionMs+
                " short_ms="+turn.shortMs+" main_ms="+turn.mainMs+" eligible="+(CalloTurn.eligible(q)?1:0)+
                " answer="+JSONObject.quote(turn.answer));
            require(turn.firstVisible>=0 && turn.calls==lab.profile.sequence-startSeq+1,"incomplete turn");
            elapsed[group][arm]+=total;
            if(!status.equals("unscored"))count[group][arm]++;
            if(status.equals("pass"))correct[group][arm]++;
            if(arm==1 && turn.path.equals("direct"))direct++;
            if(turn.path.equals("choice"))choice++;
            if(turn.stop.equals("fence") || turn.stop.equals("brace"))stopped++;
            completed++;pos++;
        }
    }

    int pairs,fastCorrect,thinkCorrect;
    long queuedMs=-1;
    void reasoning()throws Exception{
        lab.replyLimit=96;
        for(int id=0;id<12;id++){
            for(int pos=0;pos<2;pos++){
                lab.guard();
                CalloTurn t=session();
                t.budget=((id+pos)%2)*16;
                lab.progress("Callo reasoning · "+(id+1)+"/12 · budget "+t.budget);
                String q=abc(id);
                java.util.regex.Matcher m=CalloTurn.ABC.matcher(q);
                require(m.matches(),"invalid choice");
                int accepted=t.decide(q,m);
                JSONObject row=t.scores;
                int generated=row.getInt("generated");
                require(row.getInt("slot")==0 && row.getInt("passes")==1 && row.getInt("budget")==t.budget &&
                    (t.budget==0?generated==0:generated>0 && generated<=t.budget),"deliberation accounting");
                if(id>0)require(row.getInt("reuse")==59,"prefix evicted");
                boolean right=row.getString("choice").equals(ValueLab.CHOICE[id][4]);
                if(right){if(t.budget==0)fastCorrect++;else thinkCorrect++;}
                lab.log("THINK26 id="+id+" pos="+pos+" seq="+lab.profile.sequence+" ms="+t.decisionMs+
                    " right="+(right?1:0)+" accepted="+accepted+" scores="+row);
            }
            pairs++;
        }
    }

    void contention(boolean longer)throws Exception{
        String input=new JSONArray().put(McpLab.msg("user",longer?"List the first ten primes separated by commas.":"Reply with the number 42.")).toString();
        CalloTurn pending=session();
        java.util.concurrent.FutureTask<Integer> job=new java.util.concurrent.FutureTask<>(()->pending.decide(openQuestion(0),null));
        int slot;
        boolean started=false;
        try{
            try(CalloTurn.Agent agent=new CalloTurn.Agent(lab.a,input)){
                slot=agent.slot;
                new Thread(job,"callo-queued").start();
                started=true;
                long until=CalloTurn.now()+5000;
                while(!job.isDone() && CalloTurn.now()<until && !lab.stop &&
                      CalloTurn.module(lab.a).callAttr("queued").toInt()==0)Thread.sleep(10);
                require(!job.isDone() && CalloTurn.module(lab.a).callAttr("queued").toInt()>0,"missing queued request");
                infer(input,new CalloTurn.Capture(false,false,null));
            }
        }finally{
            if(started)job.get();
        }
        queuedMs=pending.scores.getLong("wait_ms");
        require(slot==1 && pending.scores.getInt("slot")==0 && queuedMs>0,"slot isolation");
        lab.log("QUEUE26 longer="+longer+" agent="+slot+" wait_ms="+queuedMs+" total_ms="+pending.decisionMs+" scores="+pending.scores);
    }

    static final String[][] FRESH={
        {"What is 17 times 8?","126","136","146","B"},
        {"Convert binary 1101 to decimal.","13","11","15","A"},
        {"Which integer is prime?","39","51","53","C"},
        {"What is 156 divided by 12?","12","13","14","B"},
        {"How many seconds are in 7 minutes?","420","490","360","A"},
        {"What is hexadecimal 1F in decimal?","16","30","31","C"},
        {"Which is largest?","0.09","0.8","0.79","B"},
        {"What is 15 percent of 80?","8","15","12","C"},
        {"Which command lists processes?","ps","cd","mv","A"},
        {"Which is a valid IPv4 address?","256.1.2.3","10.0.0.5","1.2.3.999","B"},
        {"What is the next power of two after 512?","1024","513","2048","A"},
        {"Which octal mode means rwxr-xr-x?","644","777","755","C"}
    };
    int retried,adaptiveCorrect;
    void fresh()throws Exception{
        for(int id=0;id<FRESH.length+2;id++){
            boolean known=id>=FRESH.length;
            String[] f=known?ValueLab.CHOICE[id==FRESH.length?2:9]:FRESH[id];
            String q=f[0]+"\nA. "+f[1]+"\nB. "+f[2]+"\nC. "+f[3]+"\nReply with one letter only.";
            CalloTurn t=session();
            t.adaptive=true;
            long start=CalloTurn.now();
            t.execute(q,new JSONArray().put(McpLab.msg("user",q)).toString(),CalloTurn.CALLO,b->{},true);
            boolean right=f[4].equals(ValueLab.clean(t.answer));
            if(!known && right)adaptiveCorrect++;
            if(!known && t.fast!=null)retried++;
            lab.log((known?"RETRY26":"ADAPT26")+" id="+id+" ms="+(CalloTurn.now()-start)+" retry="+(t.fast!=null?1:0)+
                    " right="+(right?1:0)+" path="+t.path+" gold="+f[4]+" scores="+(t.fast==null?t.scores:t.fast));
        }
    }

    int reused,matched,correctPrefix,editMatches;
    static String document(int group,boolean edit){
        StringBuilder s=new StringBuilder(group==0?"Read the service log. Return only the requested HTTP status as digits.\n":
                "Read these JavaScript definitions and evaluate the requested expression. Return only the integer.\n");
        for(int i=0;i<24;i++){
            int n=edit && i==0?7:i;
            if(group==0)s.append("worker[42] job=").append(100+i)
                    .append(" GET /health status=").append(n%5==0?503:200).append(" elapsed_ms=").append(i+2).append('\n');
            else s.append("function item").append(i).append("(x) { return x + ").append(n).append("; }\n");
        }
        return s.toString();
    }
    static String query(int group,int id){
        return group==0?"Requested job="+(100+id):"Evaluate item"+id+"(10).";
    }
    String probe(int group,int id,String mode,String kind,JSONArray messages,String gold)throws Exception{
        lab.shared=mode;
        long start=CalloTurn.now();
        String result=lab.infer(messages.toString());
        boolean ok=gold.equals(ValueLab.clean(result));
        if(ok)correctPrefix++;
        lab.log("PREFIX26 group="+group+" id="+id+" mode="+mode+" kind="+kind+" seq="+lab.profile.sequence+
            " ms="+lab.lastMs+" wall="+(CalloTurn.now()-start)+" first="+lab.firstMs+" decode="+lab.decodeMs+
            " tokens="+lab.generated+" reused="+lab.lastPrefix+" right="+(ok?1:0)+" hash="+result.hashCode()+
            " source="+lab.poolSource+" entries="+lab.poolEntries+" bytes="+lab.poolBytes+
            " thermal="+lab.dispatchStatus+" batteryDeciC="+lab.profile.batteryTemperature()+
            " pss="+android.os.Debug.getPss()+" free="+(lab.memory().availMem>>20));
        return result;
    }
    void checkpoints()throws Exception{
        lab.replyLimit=96;
        for(int g=0;g<2;g++){
            String doc=document(g,false);
            JSONArray seed=new JSONArray().put(McpLab.msg("user",doc+query(g,1)));
            probe(g,1,"seed","create",seed,g==0?"200":"11");
            int pos=0;
            for(int id:new int[]{10,17,15,12}){
                lab.progress("Shared prefix · "+(g==0?"Service logs":"JavaScript")+" · "+(pos+1)+"/4");
                if(pos==2){
                    CalloTurn t=session();
                    t.budget=16;
                    t.decide(openQuestion(0),null);
                    lab.log("INTERLEAVE26 group="+g+" ms="+t.decisionMs+" scores="+t.scores);
                }
                JSONArray input=new JSONArray().put(McpLab.msg("user",doc+query(g,id)));
                String gold=g==0?(id%5==0?"503":"200"):Integer.toString(id+10);
                String previous=null;
                for(String mode:((pos+g)%2==0?new String[]{"on","off"}:new String[]{"off","on"})){
                    String result=probe(g,id,mode,"pair",input,gold);
                    if(mode.equals("on") && lab.lastPrefix>0 && lab.poolSource.equals("shared"))reused++;
                    if(mode.equals("off"))require(lab.lastPrefix==0,"unexpected control hit");
                    if(previous!=null && result.equals(previous))matched++;
                    previous=result;
                }
                pos++;
            }
            JSONArray edited=new JSONArray().put(McpLab.msg("user",document(g,true)+query(g,0)));
            String reply=probe(g,0,"on","edit",edited,g==0?"200":"17");
            require(lab.lastPrefix==0,"stale checkpoint accepted");
            String full=probe(g,0,"off","edit",edited,g==0?"200":"17");
            if(reply.equals(full))editMatches++;
            lab.log("EDIT26 group="+g+" equal="+reply.equals(full));
            edited.put(McpLab.msg("assistant",reply)).put(McpLab.msg("user",query(g,5)));
            String follow=probe(g,5,"on","follow",edited,g==0?"503":"15");
            String reference=probe(g,5,"off","follow",edited,g==0?"503":"15");
            if(follow.equals(reference))editMatches++;
            lab.log("FOLLOW26 group="+g+" equal="+follow.equals(reference));
        }
        require(reused==8 && matched==8 && editMatches==4 && lab.loads==1 && lab.fallbacks==0 && lab.budgets==lab.profile.sequence,"prefix coverage or backend drift");
    }

    int multiHits,switchMatches;
    long released;
    static String service(int doc,int job){
        return "Service "+(char)('A'+doc)+"\n"+document(0,false)+query(0,job);
    }
    String request(String text)throws Exception{
        return lab.infer(new JSONArray().put(McpLab.msg("user",text)).toString());
    }
    void switching()throws Exception{
        // Reverse arm order in the second block. Start each arm with one fresh entry.
        for(int block=0;block<2;block++){
            String[] reference=new String[6];
            for(int arm=0;arm<2;arm++){
                boolean multi=arm==block;
                for(int i=0;i<6;i++){
                    int doc=i%3, job=i<3?10:17;
                    lab.shared=multi && i>0?"on":"single";
                    String answer=request(service(3*block+doc,job));
                    boolean equal=arm==0 || reference[i].equals(answer);
                    if(arm==0)reference[i]=answer;
                    else if(equal)switchMatches++;
                    boolean hit=lab.poolSource.equals("shared");
                    if(multi && hit)multiHits++;
                    lab.log("SWITCH26 block="+block+" arm="+arm+" mode="+(multi?"multi":"single")+
                        " round="+(i/3)+" doc="+doc+" seq="+lab.profile.sequence+" source="+lab.poolSource+
                        " reused="+lab.lastPrefix+" ms="+lab.lastMs+" first="+lab.firstMs+" tokens="+lab.generated+
                        " right="+((job==10?"503":"200").equals(ValueLab.clean(answer))?1:0)+" equal="+equal+
                        " entries="+lab.poolEntries+" bytes="+lab.poolBytes+" cap="+lab.poolCap+" evictions="+lab.poolEvictions+
                        " thermal="+lab.dispatchStatus+" batteryDeciC="+lab.profile.batteryTemperature());
                    boolean expected=multi && i>=3;
                    require((expected?hit && lab.lastPrefix>0:lab.poolSource.equals("saved") && lab.lastPrefix==0)
                        && lab.poolEntries==(multi?Math.min(3,i+1):1),"unexpected switching state");
                }
            }
        }
        require(multiHits==6 && switchMatches==12,"checkpoint coverage or output mismatch");
    }
    void pressure()throws Exception{
        lab.shared="on";
        int initial=lab.poolEvictions,last=-1;
        for(int doc=6;doc<15 && lab.poolEvictions==initial;doc++){
            request(service(doc,10));
            last=doc;
            require(lab.poolSource.equals("saved") && lab.poolCap==512*1024*1024,"missing pool save");
        }
        require(last>=6 && lab.poolEvictions>initial,"no eviction observed");
        request(service(last,17));
        require(lab.poolSource.equals("shared"),"lost newest entry");
        int before=lab.poolBytes;
        released=EngineBridge.trimExpertsForLab();
        request("Reply with only 42.");
        lab.log("PRESSURE26 before="+before+" released="+released+" after="+lab.poolBytes+
            " entries="+lab.poolEntries+" cap="+lab.poolCap+" evictions="+(lab.poolEvictions-initial));
        require(released==before && before>0 && lab.poolEntries==0 && lab.poolBytes==0 &&
            lab.poolCap==96*1024*1024,"pressure release or reduced cap failed");
        require(lab.poolRows==lab.profile.sequence && lab.budgets==lab.profile.sequence &&
            lab.loads==1 && lab.hmx>0 && lab.fallbacks==0,"pool trace, expert allocation or backend drift");
    }

    int interruptionCalls, resumes;
    long cancelledWait=-1, cancelledLayer=-1;
    final java.util.concurrent.atomic.AtomicBoolean cancelled=new java.util.concurrent.atomic.AtomicBoolean();
    CalloTurn interruptTurn(){
        // Falling back to a serialized readout must never count as a preemption.
        return new CalloTurn(lab.a,96,(input,capture)->{
            throw new IllegalStateException("unexpected serial readout");
        },()->cancelled.get() || lab.stop);
    }
    int queued() {
        return CalloTurn.module(lab.a).callAttr("queued").toInt();
    }
    void cancelQueued()throws Exception{
        cancelled.set(false);
        CalloTurn waiting=interruptTurn();
        java.util.concurrent.FutureTask<Boolean> job=new java.util.concurrent.FutureTask<>(()->{
            try{waiting.decide(openQuestion(0),null);return false;}
            catch(Exception failure){return cancelled.get() && waiting.calls==0;}
        });
        try(CalloTurn.Agent owner=new CalloTurn.Agent(lab.a,"queued cancel")){
            new Thread(job,"cancel-waiter").start();
            long max=CalloTurn.now()+5000;
            while(!job.isDone() && !lab.stop && queued()==0 && CalloTurn.now()<max)Thread.sleep(5);
            require(queued()==1,"waiter never queued");
            long at=CalloTurn.now();
            cancelled.set(true);
            boolean removed=job.get(3,TimeUnit.SECONDS);
            cancelledWait=CalloTurn.now()-at;
            lab.log("CANCEL26 phase=queue ms="+cancelledWait+" removed="+removed+" calls="+waiting.calls+" queued="+queued());
            require(removed && queued()==0 && waiting.calls==0,"cancelled waiter entered engine");
        }finally{cancelled.set(true);}
    }
    int awaitPhase(boolean decode)throws Exception{
        long max=CalloTurn.now()+30000;
        while(!lab.stop && CalloTurn.now()<max){
            int phase=LabProfile.layer();
            if(decode?phase==100:phase>=2 && phase<40)return phase;
            Thread.sleep(3);
        }
        throw new java.io.IOException("missed interruption phase");
    }
    void cancelPrefill()throws Exception{
        CalloTurn.Signal target=lab.signal;
        java.util.concurrent.FutureTask<long[]> job=new java.util.concurrent.FutureTask<>(()->{
            int layer=awaitPhase(false);
            long at=CalloTurn.now();
            target.cancel();
            return new long[]{at,layer};
        });
        String mode=lab.shared;
        boolean caught=false;
        lab.shared="off";
        lab.abortLayer=-1;
        try{
            new Thread(job,"stop-prefill").start();
            request(service(17,10));
        }catch(java.util.concurrent.CancellationException expected){
            caught=true;
        }finally{
            lab.shared=mode;
            lab.signal=new CalloTurn.Signal();
            EngineBridge.bind(lab.signal);
            if(!caught)job.cancel(true);
        }
        long end=CalloTurn.now();
        long[] timing=job.get(2,TimeUnit.SECONDS);
        cancelledLayer=end-timing[0];
        lab.log("CANCEL26 phase=prefill seq="+lab.profile.sequence+" requested_layer="+timing[1]+
            " after_layers="+lab.abortLayer+" ms="+cancelledLayer+" first="+lab.firstMs+" entries="+lab.poolEntries);
        require(caught && lab.abortLayer>=1 && lab.abortLayer<40 && lab.firstMs<0 && lab.poolEntries==0,
            "prefill ran through, published output or saved cancelled state");
    }
    void interrupt(boolean decode)throws Exception{
        cancelled.set(false);
        String text=decode?"List the first ten primes separated by commas.":service(17,10);
        String input=new JSONArray().put(McpLab.msg("user",text)).toString();
        lab.shared="off";
        lab.sliced=true;
        try{
            CalloTurn control=session();
            control.decide(openQuestion(0),null);
            String baseline=lab.infer(input);
            int tokens=lab.generated;
            long baseMs=lab.lastMs;
            CalloTurn urgent=interruptTurn();
            urgent.allowInterrupt=true;
            java.util.concurrent.FutureTask<Integer> job=new java.util.concurrent.FutureTask<>(()->{
                awaitPhase(decode);
                return urgent.decide(openQuestion(0),null);
            });
            String resumed;
            boolean finished=false;
            try(CalloTurn.Agent owner=new CalloTurn.Agent(lab.a,input)){
                new Thread(job,"interrupt-agent").start();
                resumed=lab.infer(input);
                finished=true;
            }finally{
                if(!finished){cancelled.set(true);job.cancel(true);}
            }
            job.get(35,TimeUnit.SECONDS);
            boolean same=baseline.equals(resumed) && tokens==lab.generated;
            boolean decision=control.scores.getString("choice").equals(urgent.scores.getString("choice"));
            String phase=decode?"D":"P";
            lab.log("RESUME26 phase="+phase+" seq="+lab.profile.sequence+" actual="+urgent.interruptedAt+
                " equal="+same+" decision="+decision+" base_ms="+baseMs+" total_ms="+lab.lastMs+
                " priority_ms="+urgent.decisionMs+" handoff_ms="+urgent.interruptMs+" tokens="+lab.generated+
                " control_tokens="+tokens+" scores="+urgent.scores);
            require(same && decision && phase.equals(urgent.interruptedAt) && urgent.scores.getBoolean("preempted")
                && urgent.scores.getInt("passes")==1 && lab.loads==1 && lab.fallbacks==0,"priority or resume mismatch");
            resumes++;
        }finally{lab.shared="on";lab.sliced=false;}
    }

    void run(){
        try{
            lab.check("2/46 · Start Python and verify upstream Callo",()->{
                lab.infer(new JSONArray().put(McpLab.msg("user","Reply with the number 42.")).toString());
                long start=CalloTurn.now();
                String version=CalloTurn.module(lab.a).get("VERSION").toString();
                lab.log("UPSTREAM_START version="+version+" start_ms="+(CalloTurn.now()-start));
                require(version.equals("0.3.2"),"unexpected Callo version");
                CalloTurn warm=session();
                warm.decide("What is two plus two?",null);
                lab.log("UPSTREAM_WARM scores="+warm.scores);
                require(warm.scores.getInt("passes")==1,"missing inference");
            });
            if(lab.failures!=0 || lab.stop){lab.log("SKIP after startup failure or cancellation");return;}
            int before=lab.profile.sequence, previousCalls=calls;
            lab.check("3/46 · Cancel a queued decision",this::cancelQueued);
            lab.check("4/46 · Stop within long prefill",this::cancelPrefill);
            lab.check("5/46 · Preempt prefill and resume",()->interrupt(false));
            lab.check("6/46 · Preempt decode and resume",()->interrupt(true));
            interruptionCalls=lab.profile.sequence-before-(calls-previousCalls);
            lab.check("7/46 · Upstream classification",this::routes);
            for(int i=0;i<32 && !lab.stop;i++){
                final int group=i/12,id=i%12;
                lab.check((8+i)+"/46 · "+new String[]{"Direct or hand off","Closed choice","Code"}[group],()->{
                    if(group!=2){block(group,id,null,null);return;}
                    JSONArray tasks=new JSONArray(new String(PhoneLab.read(lab.a.getAssets().open("humaneval14.json")),StandardCharsets.UTF_8));
                    try(JavaScriptSandbox box=JavaScriptSandbox.isSupported()?
                            JavaScriptSandbox.createConnectedInstanceAsync(lab.a.getApplicationContext()).get(10,TimeUnit.SECONDS):null){
                        block(group,id,tasks.getJSONObject(id),box);
                    }
                });
            }
            lab.check("40/46 · Thinking off versus 16 tokens",this::reasoning);
            lab.check("41/46 · Queue a decision during agent work",()->{contention(false);contention(true);});
            lab.check("42/46 · Fresh adaptive questions",this::fresh);
            lab.check("43/46 · Coverage",()->{
                require(pairs==12 && queuedMs>0,"missing upstream tests");
                require(scored==24 && completed==76 && upstream==24 && lab.profile.sequence==calls+1+interruptionCalls,"incomplete run");
                require(lab.budgets==lab.profile.sequence && lab.loads==1 && lab.hmx>0 && lab.fallbacks==0,"cache or engine drift");
            });
            lab.check("44/46 · Shared prompt comparison",this::checkpoints);
            lab.check("45/46 · Alternate three service logs",this::switching);
            lab.check("46/46 · Eviction and memory release",this::pressure);
        }finally{lab.replyLimit=96;lab.shared="on";}
    }

    String summary(){
        StringBuilder s=new StringBuilder("Beta 26 · resumed "+resumes+"/2 · Stop queue "+cancelledWait+" ms · prefill "+cancelledLayer+" ms\nSwitch hits "+multiHits+"/6 · identical "+switchMatches+"/12 · released "+(released>>20)+" MiB\nPrefix hits "+reused+"/8 · identical "+matched+"/8 · graded "+correctPrefix+"/26 · Adaptive "+adaptiveCorrect+"/12 · retries "+retried+"\nChoice accuracy off "+fastCorrect+"/12 · thinking "+thinkCorrect+"/12 · queue "+queuedMs+" ms\nCallo routes "+scored+"/24 · correct "+raw+" → "+guarded+" · false direct "+unsafe+
            "\nTurns "+completed+"/76 · direct "+direct+"/12 · one-pass choices "+choice+"/12 · code stops "+stopped);
        for(int g=0;g<3;g++){
            s.append("\n").append(new String[]{"Short","Choice","Code"}[g]);
            for(int a=0;a<5;a++)if(elapsed[g][a]>0)s.append(String.format(Locale.US," · %s %d/%d %.1fs",
                new String[]{"Main","Callo","Brief","Stop","Hint"}[a],correct[g][a],count[g][a],elapsed[g][a]/1000.0));
        }
        return s.toString();
    }
}
