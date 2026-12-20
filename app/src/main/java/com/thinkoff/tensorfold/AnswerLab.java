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
        return new CalloTurn(lab.a,lab.replyLimit,this::infer,()->lab.stop);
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
            lab.progress("Beta 23 · "+(completed+1)+"/76 · "+new String[]{"Short answers","One-letter choices","HumanEval JS"}[group]);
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
            lab.log("TURN23 group="+group+" id="+id+" task="+(group==2?task.getInt("id"):group==0?OPEN[id]:id)+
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
                lab.log("THINK23 id="+id+" pos="+pos+" seq="+lab.profile.sequence+" ms="+t.decisionMs+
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
        lab.log("QUEUE23 longer="+longer+" agent="+slot+" wait_ms="+queuedMs+" total_ms="+pending.decisionMs+" scores="+pending.scores);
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
    int retried,adaptiveCorrect,blocks;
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
            lab.log((known?"RETRY23":"ADAPT23")+" id="+id+" ms="+(CalloTurn.now()-start)+" retry="+(t.fast!=null?1:0)+
                    " right="+(right?1:0)+" path="+t.path+" gold="+f[4]+" scores="+(t.fast==null?t.scores:t.fast));
        }
    }

    // Comparable log-reading tasks with one long common prefix and distinct queries.
    void logs(int size,int probe)throws Exception{
        StringBuilder prompt=new StringBuilder("Read this service log. Return only the numeric HTTP status for the requested job.\n");
        for(int i=0;i<24;i++)prompt.append("worker[42] job=").append(100+i)
            .append(" GET /health status=").append(i%5==0?503:200).append(" elapsed_ms=").append(i+2).append('\n');
        int id=new int[]{110,117,115,112}[probe];
        prompt.append("Requested job=").append(id);
        int hits=lab.hits,misses=lab.misses;
        String output=lab.infer(new JSONArray().put(McpLab.msg("user",prompt.toString())).toString());
        lab.log("LOG23 block="+blocks+" mib="+size+" probe="+probe+" ms="+lab.lastMs+
            " first="+lab.firstMs+" decode="+lab.decodeMs+" tokens="+lab.generated+
            " hits="+(lab.hits-hits)+" misses="+(lab.misses-misses)+" thermal="+lab.dispatchStatus+
            " batteryDeciC="+lab.profile.batteryTemperature()+" pss="+android.os.Debug.getPss()+" free="+(lab.memory().availMem>>20)+
            " right="+(ValueLab.clean(output).equals(id%5==0?"503":"200")?1:0));
    }

    // Each allocation starts cold. Mirror the order to balance linear drift.
    void caches()throws Exception{
        int[] sizes={2048,512,1024,1024,512,2048};
        for(int size:sizes){
            lab.guard();
            lab.release("cache_block");
            lab.budget=size;
            lab.replyLimit=96;
            int loads=lab.loads,hmx=lab.hmx;
            lab.progress("Expert cache "+size+" MiB · "+(blocks+1)+"/6");
            lab.slots=0;
            lab.infer(new JSONArray().put(McpLab.msg("user","Reply only with 42.")).toString());
            long slots=size*1048576L/983052L;
            require(lab.loads==loads+1 && lab.slots==slots && lab.subset==slots*983052L/1024,"wrong allocation");
            lab.log("LOAD23 block="+blocks+" mib="+size+" slots="+lab.slots+" warm_ms="+lab.lastMs);
            String[] tasks={"List the first ten prime numbers separated by commas.",
                    "Write a JavaScript function that returns the sum of an array. Code only.",
                    "Explain in two sentences why a file may be readable but not writable."};
            for(int round=0;round<2;round++){
                for(int i=0;i<tasks.length;i++){
                    long start=CalloTurn.now();
                    int hits=lab.hits,misses=lab.misses;
                    String answer=lab.infer(new JSONArray().put(McpLab.msg("user",tasks[i])).toString());
                    lab.log("CACHE23 block="+blocks+" mib="+size+" round="+round+" task="+i+
                        " ms="+lab.lastMs+" first="+lab.firstMs+" decode="+lab.decodeMs+
                        " tokens="+lab.generated+" hash="+answer.hashCode()+" hits="+(lab.hits-hits)+
                        " misses="+(lab.misses-misses)+" thermal="+lab.dispatchStatus+
                        " batteryDeciC="+lab.profile.batteryTemperature()+" pss="+android.os.Debug.getPss()+" free="+(lab.memory().availMem>>20)+
                        " elapsed="+(CalloTurn.now()-start));
                }
            }
            require(lab.loads==loads+1 && lab.hmx>hmx && lab.fallbacks==0,"cache block backend drift");
            logs(size,0);
            logs(size,1);
            for(int i=0;i<4;i++){
                CalloTurn t=session();
                t.budget=(i%2)*16;
                java.util.regex.Matcher m=CalloTurn.ABC.matcher(abc(i));
                require(m.matches(),"cache choice");
                t.decide(abc(i),m);
                lab.log("CDEC23 block="+blocks+" mib="+size+" task="+i+" ms="+t.decisionMs+" scores="+t.scores);
            }
            require(lab.loads==loads+1 && lab.fallbacks==0,"decision backend drift");
            logs(size,2);
            logs(size,3);
            require(lab.loads==loads+1 && lab.fallbacks==0,"log backend drift");
            blocks++;
        }
    }

    void run(){
        try{
            lab.check("2/40 · Start Python and verify upstream Callo",()->{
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
            lab.check("3/40 · Upstream classification",this::routes);
            for(int i=0;i<32 && !lab.stop;i++){
                final int group=i/12,id=i%12;
                lab.check((4+i)+"/40 · "+new String[]{"Direct or hand off","Closed choice","Code"}[group],()->{
                    if(group!=2){block(group,id,null,null);return;}
                    JSONArray tasks=new JSONArray(new String(PhoneLab.read(lab.a.getAssets().open("humaneval14.json")),StandardCharsets.UTF_8));
                    try(JavaScriptSandbox box=JavaScriptSandbox.isSupported()?
                            JavaScriptSandbox.createConnectedInstanceAsync(lab.a.getApplicationContext()).get(10,TimeUnit.SECONDS):null){
                        block(group,id,tasks.getJSONObject(id),box);
                    }
                });
            }
            lab.check("36/40 · Thinking off versus 16 tokens",this::reasoning);
            lab.check("37/40 · Queue a decision during agent work",()->{contention(false);contention(true);});
            lab.check("38/40 · Fresh adaptive questions",this::fresh);
            lab.check("39/40 · Coverage",()->{
                require(pairs==12 && queuedMs>0,"missing upstream tests");
                require(scored==24 && completed==76 && upstream==24 && lab.profile.sequence==calls+1,"incomplete run");
                require(lab.budgets==lab.profile.sequence && lab.loads==1 && lab.hmx>0 && lab.fallbacks==0,"cache or engine drift");
            });
            lab.check("40/40 · Expert cache comparison",this::caches);
        }finally{lab.replyLimit=96;lab.budget=LabMemory.DEFAULT;}
    }

    String summary(){
        StringBuilder s=new StringBuilder("Cache blocks "+blocks+"/6 · Adaptive "+adaptiveCorrect+"/12 · retries "+retried+"\nChoice accuracy off "+fastCorrect+"/12 · thinking "+thinkCorrect+"/12 · queue "+queuedMs+" ms\nCallo routes "+scored+"/24 · correct "+raw+" → "+guarded+" · false direct "+unsafe+
            "\nTurns "+completed+"/76 · direct "+direct+"/12 · one-pass choices "+choice+"/12 · code stops "+stopped);
        for(int g=0;g<3;g++){
            s.append("\n").append(new String[]{"Short","Choice","Code"}[g]);
            for(int a=0;a<5;a++)if(elapsed[g][a]>0)s.append(String.format(Locale.US," · %s %d/%d %.1fs",
                new String[]{"Main","Callo","Brief","Stop","Hint"}[a],correct[g][a],count[g][a],elapsed[g][a]/1000.0));
        }
        return s.toString();
    }
}
