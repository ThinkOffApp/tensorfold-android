package com.thinkoff.tensorfold;

import androidx.javascriptengine.JavaScriptSandbox;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.json.JSONArray;
import org.json.JSONObject;
import static com.thinkoff.tensorfold.PhoneLab.require;
import static com.thinkoff.tensorfold.CalloTurn.now;

/** Timed diagnostics only. The shell receives fixed programs, never generated text. */
final class WorkLab {
    final PhoneLab lab;
    final AnswerLab runner;
    final long[][] elapsed=new long[2][3];
    final int[][] passed=new int[2][3], count=new int[2][3];
    WorkLab(PhoneLab l,AnswerLab r){lab=l;runner=r;}

    // Specification, initial expression, three possible patches, independent expected values.
    static final String[][] FIX={
        {"round a/b up to whole pages","a/b","(a+b-1)/b","a/b+1","a%b","4 3 1"},
        {"absolute difference of a and b","a-b","b-a","a>b?a-b:b-a","a+b","7 4 2"},
        {"smaller of a and b","a","a>b?a:b","a+b","a<b?a:b","3 2 1"},
        {"bytes left after taking b from a, floored at zero","a-b","a>b?a-b:0","b>a?b-a:0","a%b","7 4 0"},
        {"remaining space in a block of b after a bytes, zero if aligned","b-a%b","a%b","(b-a%b)%b","a/b","2 0 2"},
        {"number of complete groups of b in a","a%b","(a+b-1)/b","b/a","a/b","3 3 0"}
    };
    static String run(int id,int patch)throws Exception{
        boolean verbose=id>=FIX.length;
        String[] f=FIX[id%FIX.length];
        String cmd=(verbose?"PS4='TRACE '; set -x\n":"")+"set -- "+f[5]+"\nfailed=0\ni=0\nfor pair in 10:3 6:2 1:3; do\n"+
            " a=${pair%:*}; b=${pair#*:}; i=$((i+1)); got=$(("+f[patch+1]+"))\n"+
            " if [ \"$got\" = \"$1\" ]; then status=PASS; else status=FAIL; failed=$((failed+1)); fi\n"+
            " echo \"$status case=$i a=$a b=$b expected=$1 got=$got\"; shift\ndone\nset +x\n"+
            "echo \"tests=3 failed=$failed\"\nexit \"$failed\"";
        Process p=new ProcessBuilder(new java.io.File("/system/bin/sh").exists()?"/system/bin/sh":"/bin/sh","-c",cmd)
            .redirectErrorStream(true).start();
        try{
            require(p.waitFor(3,TimeUnit.SECONDS),"shell timed out");
            String out=new String(PhoneLab.read(p.getInputStream()),StandardCharsets.UTF_8).trim();
            require(LiveAnswer.condense(out).split("\n").length==4 && out.endsWith("failed="+p.exitValue()),"invalid test output "+out);
            return out;
        }finally{p.destroy();}
    }
    String chat(String q,String system)throws Exception{
        return new JSONArray().put(McpLab.msg("system",system)).put(McpLab.msg("user",q)).toString();
    }
    // Select from the same three labels as the agent. Rejected decisions pay full fallback cost.
    String choose(int arm,String state,String ask,String[] opts,JSONArray trace)throws Exception{
        long start=now();
        CalloTurn t=runner.session();
        int pick=-1;
        String path="agent";
        if(arm==2 && !ask.startsWith("Which replacement")){
            pick=java.util.Arrays.asList(opts).indexOf(LiveAnswer.read(state,ask));
            path="parser";
        }
        else if(arm!=0){
            t.adaptive=true;
            if(ask.startsWith("Which replacement"))t.threshold=CalloTurn.PATCH_THRESHOLD;
            pick=t.select(state,ask,opts);
            path=t.fast==null?"callo":"retry";
        }
        if(pick<0){
            if(arm!=0)path="fallback";
            String q=state+"\n"+ask+"\nA. "+opts[0]+"\nB. "+opts[1]+"\nC. "+opts[2]+"\nReply with one letter only.";
            t.execute(q,chat(q,runner.system),CalloTurn.MAIN,b->{},true);
            String a=ValueLab.clean(t.answer);
            if(a.matches("[ABC]"))pick=a.charAt(0)-'A';
        }
        trace.put(new JSONObject().put("path",path).put("ms",now()-start).put("state",state).put("ask",ask)
            .put("options",new JSONArray(opts)).put("pick",pick).put("answer",t.answer).put("scores",t.scores)
            .put("fast",t.fast).put("calls",t.calls).put("tokens",t.tokens));
        return pick<0?"":opts[pick];
    }
    void record(int g,int id,int arm,int pos,long start,int thermal,int before,String status,JSONObject row)throws Exception{
        long ms=now()-start;
        elapsed[g][arm]+=ms;count[g][arm]++;
        if("pass".equals(status))passed[g][arm]++;
        lab.log("WORK28 "+row.put("group",g==0?"shell":"code").put("id",id).put("arm",arm).put("pos",pos)
            .put("ms",ms).put("status",status).put("cap",lab.replyLimit).put("thermal",thermal)
            .put("start",before+1).put("end",lab.profile.sequence));
    }
    void shell()throws Exception{
        for(int i=0;i<2*FIX.length;i++)for(int pos=0;pos<3;pos++){
            lab.guard();
            lab.progress("Shell repair "+(i+1)+"/12 · "+(pos+1)+"/3");
            int arm=FinalLab.armIndex(i,pos),thermal=lab.profile.thermal(),before=lab.profile.sequence;
            String[] f=FIX[i%FIX.length],opts={f[2],f[3],f[4]};
            JSONArray steps=new JSONArray();
            long start=now();
            String log=run(i,0);
            require(LiveAnswer.summary(log)>0,"fixture already passes");
            String first=choose(arm,log,"Which case failed first?",new String[]{"1","2","3"},
                steps);
            String patch=choose(arm,"Goal: "+f[0]+"\nCurrent: "+f[1]+"\n"+log,
                "Which replacement expression fixes the function?",opts,steps);
            int index=java.util.Arrays.asList(opts).indexOf(patch)+1;
            String result=run(i,index);
            int n=LiveAnswer.summary(result);
            require(n>=0,"missing summary");
            String verdict=choose(arm,result,"What is the test outcome?",new String[]{"all pass","some fail","all fail"},
                steps);
            boolean fixed=index>0 && n==0;
            boolean ok=fixed && first.equals(LiveAnswer.first(log)) && verdict.equals("all pass");
            record(0,i,arm,pos,start,thermal,before,ok?"pass":"wrong",new JSONObject().put("steps",steps)
                .put("fixed",fixed).put("first",LiveAnswer.first(log)).put("failed",n).put("patch",index));
        }
    }
    void code()throws Exception{
        JSONArray tasks=new JSONArray(new String(PhoneLab.read(lab.a.getAssets().open("humaneval14.json")),StandardCharsets.UTF_8));
        lab.replyLimit=192;
        try(JavaScriptSandbox box=JavaScriptSandbox.isSupported()?JavaScriptSandbox.createConnectedInstanceAsync(
                lab.a.getApplicationContext()).get(10,TimeUnit.SECONDS):null){
            for(int i=0;i<tasks.length();i++)for(int pos=0;pos<3;pos++){
                lab.guard();
                lab.progress("HumanEval JS "+(i+1)+"/8 · "+(pos+1)+"/3");
                JSONObject task=tasks.getJSONObject(i);
                String q="Complete the following JavaScript function. Return only the complete function definition, without markdown or tests.\n"+task.getString("prompt");
                int arm=FinalLab.armIndex(i,pos),thermal=lab.profile.thermal(),before=lab.profile.sequence;
                long start=now();
                CalloTurn t=runner.session();
                t.execute(q,chat(q,runner.system),
                    arm==0?CalloTurn.MAIN:arm==1?CalloTurn.CODE_STOP:LiveAnswer.policy(q),b->{},true);
                long infer=now()-start;
                String raw=FinalLab.grade(box,task,t.answer);
                String normalized=CodeLab.normalize(t.answer);
                String status=normalized.equals(t.answer)?raw:FinalLab.grade(box,task,normalized);
                record(1,task.getInt("id"),arm,pos,start,thermal,before,status,new JSONObject().put("infer",infer).put("raw",raw)
                    .put("tokens",t.tokens).put("answer",t.answer).put("stop",t.stop).put("tests",task.getJSONArray("inputs").length()));
            }
            require(box!=null,"JS sandbox unavailable, code unscored");
        }finally{lab.replyLimit=96;}
    }
    String report(){
        StringBuilder s=new StringBuilder();
        for(int a=0;a<3;a++){
            long total=elapsed[0][a]+elapsed[1][a],base=elapsed[0][0]+elapsed[1][0];
            s.append(String.format(Locale.US,"\n%s shell %d/%d %.1fs · JS %d/%d %.1fs · combined %.1fs",
                new String[]{"Agent","Callo + code stop","Hybrid + compact code"}[a],
                passed[0][a],count[0][a],elapsed[0][a]/1000.,passed[1][a],count[1][a],elapsed[1][a]/1000.,total/1000.));
            if(a>0 && count[0][a]==12 && count[1][a]==8 && base>0)
                s.append(String.format(Locale.US," · %.1f%% saved",100.-100.*total/base));
        }
        return s.toString();
    }
}
