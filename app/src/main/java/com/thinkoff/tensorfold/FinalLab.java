package com.thinkoff.tensorfold;

import androidx.javascriptengine.JavaScriptSandbox;
import androidx.javascriptengine.JavaScriptIsolate;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;
import static com.thinkoff.tensorfold.ChoiceLab.field;
import static com.thinkoff.tensorfold.PhoneLab.require;

/** Each workload uses a Williams design, including the unmodified eight-expert control. */
final class FinalLab {
    static final int[] ARMS={19,14,15,16,17,18};
    static final String[] NAMES={"Control","Beta","Top 6","Top 4","Resident","Adaptive"};
    static final int[] ORDER={0,1,5,2,4,3};
    static final int[] CAPS={256,96,192};
    static int armIndex(int block,int position){return (ORDER[position]+block)%6;}
    static String decision(int id,int variant){
        return TrialLab.request(id,variant,0,false,false).replace("\"cut\":","\"finalProbe\":true,\"cut\":");
    }
    final PhoneLab lab;
    final int[] correct=new int[2], graded=new int[6], passed=new int[6];
    final long[] ms=new long[6], intervals=new long[6];
    int trials,decisions,changed,shortRuns;
    FinalLab(PhoneLab lab){this.lab=lab;}

    void decisions()throws Exception{
        for(int id=0;id<16;id++)for(int k=0;k<2;k++){
            int v=(k+id)%2;
            ChoiceLab.Row r=lab.suite.score("kind=decision id="+id+" arm="+v,decision(id,v));
            int label=TrialLab.label(id);
            lab.log("FINAL_DECISION id="+id+" arm="+v+" label="+label+" winner="+r.winner+
                " mass="+r.mass+" total_ms="+lab.lastMs+" seq="+lab.profile.sequence);
            require(field(r.raw,"direct")==v && field(r.raw,"threshold")==14,"decision dispatch");
            if(r.winner==label)correct[v]++;
            decisions++;
        }
    }

    static String grade(JavaScriptSandbox box,JSONObject task,String output)throws Exception{
        if(box==null)return "unscored";
        try(JavaScriptIsolate iso=box.createIsolate()){
            String result=iso.evaluateJavaScriptAsync(CodeLab.script(task,output)).get(3,TimeUnit.SECONDS);
            return task.getJSONArray("expected").toString().equals(result)?"pass":"wrong";
        }catch(java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e){
            return e.getClass().getSimpleName();
        }
    }

    void block(int kind,int id,JSONArray tasks,JavaScriptSandbox box)throws Exception{
        String prompt,expected=null;
        JSONObject task=null;
        lab.replyLimit=CAPS[kind];
        if(kind==0){
            prompt="Write a detailed 1200-word science article for students about "+StreamLab.TOPICS[id]+
                ". Begin directly with the article and include examples in each section.";
        }else if(kind==1){
            int a=31+id,b=17-id,c=54+id;
            prompt="Read the shell output. Return only a JSON array of PIDs with CPU above 30, in descending CPU order.\n"+
                "$ ps -eo pid,pcpu\nPID %CPU\n"+a+" 48.0\n99 29.0\n"+b+" 33.0\n"+c+" 72.0\n51 30.0";
            expected="["+c+","+a+","+b+"]";
        }else{
            task=tasks.getJSONObject(id);
            prompt="Complete the following JavaScript function. Return only the complete function definition, without markdown or tests.\n"+task.getString("prompt");
        }
        String input=new JSONArray().put(McpLab.msg("user",prompt)).toString();
        String[] fingerprints=new String[6];
        for(int pos=0;pos<6;pos++){
            int i=armIndex(id,pos),arm=ARMS[i];
            lab.progress("Beta 18 · "+(trials+1)+"/108 · "+NAMES[i]);
            String output=lab.infer("[{\"lab_decode\":"+arm+","+input.substring(2));
            int n=lab.generated,t=lab.decodeMs;
            String s=lab.decodeRow;
            String status=kind==0?"article":kind==1?(expected.equals(output.replaceAll("\\s",""))?"pass":"wrong"):grade(box,task,output);
            lab.log("FINAL_RUN kind="+kind+" block="+id+" pos="+pos+" task="+(task==null?id:task.getInt("id"))+
                " status="+status+" seq="+lab.profile.sequence+" cap="+lab.replyLimit+" generated="+n+
                " decode_ms="+t+" first_ms="+lab.firstMs+" total_ms="+lab.lastMs+" reuse="+lab.lastPrefix+
                " thermal="+lab.dispatchStatus+" "+s);
            require(n>=1 && n<=lab.replyLimit && t>=0 && lab.lastPrefix==0 && field(s,"arm")==arm &&
                field(s,"gate")==3 && field(s,"pf")==4 && field(s,"draft")==1,"decode settings or timing");
            int lanes=field(s,"lanes"),kept=field(s,"kept");
            require(kept>=4*lanes && kept<=8*lanes && (arm==18 || kept==lanes*(arm==15?6:arm==16?4:8)),"expert count");
            fingerprints[i]=StreamLab.signature(s,n);
            if(kind==0){
                require(lanes>0 && t>0 && n>1,"no timed decode");
                ms[i]+=t;intervals[i]+=n-1;
                if(n<lab.replyLimit)shortRuns++;
            }else if(!status.equals("unscored")){
                graded[i]++;
                if(status.equals("pass"))passed[i]++;
            }
            trials++;
        }
        for(int i=1;i<6;i++)if(!fingerprints[0].equals(fingerprints[i]))changed++;
    }

    void run(){
        try{
            lab.check("2/22 · Warm up",()->lab.chat());
            lab.check("3/22 · Decision scoring",this::decisions);
            for(int k=0;k<3;k++)for(int b=0;b<6;b++){
                final int kind=k,id=b;
                lab.check((4+6*k+b)+"/22 · "+new String[]{"Article","Shell","HumanEval JS"}[k],()->{
                    if(kind!=2){block(kind,id,null,null);return;}
                    JSONArray tasks=new JSONArray(new String(PhoneLab.read(lab.a.getAssets().open("humaneval14.json")),StandardCharsets.UTF_8));
                    try(JavaScriptSandbox box=JavaScriptSandbox.isSupported()?
                            JavaScriptSandbox.createConnectedInstanceAsync(lab.a.getApplicationContext()).get(10,TimeUnit.SECONDS):null){
                        block(kind,id,tasks,box);
                    }
                });
            }
            lab.check("22/22 · Verify coverage",()->{
                require(trials==108 && decisions==32 && lab.budgets==141,"missing rows or cache allocation");
                require(lab.hmx>0 && lab.fallbacks==0 && lab.loads==1,"engine changed or Hexagon unavailable");
            });
        }finally{lab.replyLimit=96;}
    }

    String summary(){
        StringBuilder s=new StringBuilder("Decision scores "+decisions+"/32 · correct "+correct[0]+" vs "+correct[1]+
            "\nDecode "+trials+"/108 · differences "+changed+" · short articles "+shortRuns);
        for(int i=0;i<6;i++)if(ms[i]>0)s.append(String.format(Locale.US,"\n%s %.2f tok/s · passed %d/%d",
            NAMES[i],1000.0*intervals[i]/ms[i],passed[i],graded[i]));
        return s.toString();
    }
}
