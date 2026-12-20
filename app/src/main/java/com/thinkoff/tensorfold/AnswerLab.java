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
    static final int[] CODE={CalloTurn.MAIN,CalloTurn.CODE_STOP,CalloTurn.CODE_FIRST};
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
        if(group==1)return new int[]{id%2,1-id%2};
        int[] order=FinalLab.ORDER[id%6].clone();
        if(group==2)for(int i=0;i<3;i++)order[i]=CODE[order[i]];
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
            lab.progress("Beta 21 · "+(completed+1)+"/84 · "+new String[]{"Short answers","One-letter choices","HumanEval JS"}[group]);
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
            lab.log("TURN21 group="+group+" id="+id+" task="+(group==2?task.getInt("id"):group==0?OPEN[id]:id)+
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
                boolean right=row.getString("choice").equals(ValueLab.CHOICE[id][4]);
                if(right){if(t.budget==0)fastCorrect++;else thinkCorrect++;}
                lab.log("THINK21 id="+id+" pos="+pos+" seq="+lab.profile.sequence+" ms="+t.decisionMs+
                    " right="+(right?1:0)+" accepted="+accepted+" scores="+row);
            }
            pairs++;
        }
    }

    void contention()throws Exception{
        String input=new JSONArray().put(McpLab.msg("user","Reply with the number 42.")).toString();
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
        lab.log("QUEUE21 agent="+slot+" wait_ms="+queuedMs+" total_ms="+pending.decisionMs+" scores="+pending.scores);
    }

    void run(){
        try{
            lab.check("2/38 · Start Python and verify upstream Callo",()->{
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
            lab.check("3/38 · Upstream classification",this::routes);
            for(int i=0;i<32 && !lab.stop;i++){
                final int group=i/12,id=i%12;
                lab.check((4+i)+"/38 · "+new String[]{"Direct or hand off","Closed choice","Code"}[group],()->{
                    if(group!=2){block(group,id,null,null);return;}
                    JSONArray tasks=new JSONArray(new String(PhoneLab.read(lab.a.getAssets().open("humaneval14.json")),StandardCharsets.UTF_8));
                    try(JavaScriptSandbox box=JavaScriptSandbox.isSupported()?
                            JavaScriptSandbox.createConnectedInstanceAsync(lab.a.getApplicationContext()).get(10,TimeUnit.SECONDS):null){
                        block(group,id,tasks.getJSONObject(id),box);
                    }
                });
            }
            lab.check("36/38 · Thinking off versus 16 tokens",this::reasoning);
            lab.check("37/38 · Queue a decision during agent work",this::contention);
            lab.check("38/38 · Coverage",()->{
                require(pairs==12 && queuedMs>0,"missing upstream tests");
                require(scored==24 && completed==84 && upstream==24 && lab.profile.sequence==calls+1,"incomplete run");
                require(lab.budgets==lab.profile.sequence && lab.loads==1 && lab.hmx>0 && lab.fallbacks==0,"cache or engine drift");
            });
        }finally{lab.replyLimit=96;}
    }

    String summary(){
        StringBuilder s=new StringBuilder("Choice accuracy off "+fastCorrect+"/12 · thinking "+thinkCorrect+"/12 · queue "+queuedMs+" ms\nCallo routes "+scored+"/24 · correct "+raw+" → "+guarded+" · false direct "+unsafe+
            "\nTurns "+completed+"/84 · direct "+direct+"/12 · one-pass choices "+choice+"/12 · code stops "+stopped);
        for(int g=0;g<3;g++){
            s.append("\n").append(new String[]{"Short","Choice","Code"}[g]);
            for(int a=0;a<5;a++)if(elapsed[g][a]>0)s.append(String.format(Locale.US," · %s %d/%d %.1fs",
                new String[]{"Main","Callo","Brief","Stop","Hint"}[a],correct[g][a],count[g][a],elapsed[g][a]/1000.0));
        }
        return s.toString();
    }
}
