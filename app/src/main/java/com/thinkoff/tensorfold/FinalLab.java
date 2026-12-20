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

/** Six permutations per workload. The two added coding tasks rotate positions. */
final class FinalLab {
    static final int[] ARMS={19,18,16};
    static final String[] NAMES={"Fidelity","Adaptive","Performance"};
    static final int[][] ORDER={{0,1,2},{1,2,0},{2,0,1},{2,1,0},{1,0,2},{0,2,1}};
    static final int[] CAPS={256,96,192};
    static int armIndex(int block,int position){return ORDER[block%6][position];}
    static String decision(int id,int variant){
        return DecisionRouter.request(RouteSuite.input(id),DecisionRouter.COMPACT,0)
            .replace("\"variant\":0,", "\"variant\":"+variant+",\"finalProbe\":true,");
    }
    final PhoneLab lab;
    final int[] correct=new int[2], routed=new int[2], graded=new int[3], passed=new int[3];
    final int[] semantic=new int[3], format=new int[3], exact=new int[3];
    final long[] ms=new long[3], intervals=new long[3];
    int trials,decisions,changed,shortRuns;
    FinalLab(PhoneLab lab){this.lab=lab;}

    void decisions()throws Exception{
        // Compile and save the shared system prefix outside the paired timing sample.
        lab.suite.score("kind=warmup",decision(0,0));
        for(int id=0;id<RouteSuite.COUNT;id++)for(int k=0;k<2;k++){
            int v=(k+id)%2;
            ChoiceLab.Row r=lab.suite.score("kind=decision id="+id+" arm="+v,decision(id,v));
            int label=RouteSuite.expected(id);
            DecisionRouter.Result result=new DecisionRouter.Result(r,0);
            lab.log("FINAL_DECISION id="+id+" arm="+v+" label="+label+" winner="+r.winner+
                " route="+result.route+" fallback="+(result.fallback?1:0)+" reuse="+field(r.raw,"reuse")+
                " mass="+r.mass+" total_ms="+lab.lastMs+" seq="+lab.profile.sequence);
            require(field(r.raw,"direct")==v && field(r.raw,"threshold")==14 &&
                field(r.raw,"reuse")==DecisionRouter.CUT[DecisionRouter.COMPACT],"decision dispatch or prefix");
            if(r.winner==label)correct[v]++;
            if(result.route==label)routed[v]++;
            decisions++;
        }
    }

    static boolean pidFormat(String output){
        return output.trim().matches("\\[\\s*(?:(?:0|[1-9][0-9]*)(?:\\s*,\\s*(?:0|[1-9][0-9]*))*)?\\s*\\]");
    }

    static boolean pidOrder(String output,String expected){
        String text=output.trim();
        if(text.startsWith("```")){
            int end=text.indexOf("```",3);
            if(end<0)return false;
            text=text.substring(3,end).trim().replaceFirst("(?i)^json\\s+","").trim();
        }
        if(!text.startsWith("[") || !text.endsWith("]"))return false;
        try{
            JSONArray list=new JSONArray(text), gold=new JSONArray(expected);
            if(list.length()!=gold.length())return false;
            for(int i=0;i<list.length();i++){
                Object value=list.get(i);
                if(value instanceof JSONObject){
                    JSONObject obj=(JSONObject)value;
                    if(obj.has("pid")==obj.has("PID"))return false;
                    value=obj.get(obj.has("pid")?"pid":"PID");
                }
                if(!(value instanceof Number) || ((Number)value).doubleValue()!=gold.getInt(i))return false;
            }
            return true;
        }catch(org.json.JSONException e){return false;}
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
        String[] fingerprints=new String[3];
        for(int pos=0;pos<3;pos++){
            int i=armIndex(id,pos),arm=ARMS[i];
            lab.progress("Beta 19 · "+(trials+1)+"/60 · "+NAMES[i]);
            String output=lab.infer("[{\"lab_decode\":"+arm+","+input.substring(2));
            int n=lab.generated,t=lab.decodeMs;
            String s=lab.decodeRow;
            boolean shape=kind==1 && pidFormat(output), ordered=kind==1 && pidOrder(output,expected);
            String status=kind==0?"article":kind==1?(shape && ordered?"pass":"wrong"):grade(box,task,output);
            if(ordered)semantic[i]++;
            if(shape)format[i]++;
            if(kind==1 && shape && ordered)exact[i]++;
            lab.log("FINAL_RUN kind="+kind+" block="+id+" pos="+pos+" task="+(task==null?id:task.getInt("id"))+
                " pidFormat="+(shape?1:0)+" pidOrder="+(ordered?1:0)+" status="+status+" seq="+lab.profile.sequence+" cap="+lab.replyLimit+" generated="+n+
                " decode_ms="+t+" first_ms="+lab.firstMs+" total_ms="+lab.lastMs+" reuse="+lab.lastPrefix+
                " thermal="+lab.dispatchStatus+" "+s);
            require(n>=1 && n<=lab.replyLimit && t>=0 && lab.lastPrefix==0 && field(s,"arm")==arm &&
                field(s,"gate")==3 && field(s,"pf")==4 && field(s,"draft")==1,"decode settings or timing");
            int lanes=field(s,"lanes"),kept=field(s,"kept");
            require(kept>=4*lanes && kept<=8*lanes && (arm==18 || kept==lanes*(arm==16?4:8)),"expert count");
            fingerprints[i]=StreamLab.signature(s,n);
            if(kind==0){
                require(lanes>0 && t>0 && n>1,"no timed decode");
                ms[i]+=t;intervals[i]+=n-1;
                if(n<lab.replyLimit)shortRuns++;
            }else if(kind==2 && !status.equals("unscored")){
                graded[i]++;
                if(status.equals("pass"))passed[i]++;
            }
            trials++;
        }
        for(int i=1;i<3;i++)if(!fingerprints[0].equals(fingerprints[i]))changed++;
    }

    void run(){
        try{
            lab.check("2/24 · Warm up",()->lab.chat());
            lab.check("3/24 · Decision scoring",this::decisions);
            for(int k=0;k<3;k++)for(int b=0;b<(k==2?8:6);b++){
                final int kind=k,id=b;
                lab.check((4+6*k+b)+"/24 · "+new String[]{"Article","Shell","HumanEval JS"}[k],()->{
                    if(kind!=2){block(kind,id,null,null);return;}
                    JSONArray tasks=new JSONArray(new String(PhoneLab.read(lab.a.getAssets().open("humaneval14.json")),StandardCharsets.UTF_8));
                    try(JavaScriptSandbox box=JavaScriptSandbox.isSupported()?
                            JavaScriptSandbox.createConnectedInstanceAsync(lab.a.getApplicationContext()).get(10,TimeUnit.SECONDS):null){
                        block(kind,id,tasks,box);
                    }
                });
            }
            lab.check("24/24 · Verify coverage",()->{
                require(trials==60 && decisions==48 && lab.budgets==110,"missing rows or cache allocation");
                require(lab.hmx>0 && lab.fallbacks==0 && lab.loads==1,"engine changed or Hexagon unavailable");
            });
        }finally{lab.replyLimit=96;}
    }

    String summary(){
        StringBuilder s=new StringBuilder("Compact scores "+decisions+"/48 · raw "+correct[0]+" vs "+correct[1]+
            "\nAfter fallback "+routed[0]+" vs "+routed[1]+" of 24"+
            "\nDecode "+trials+"/60 · differences "+changed+" · short articles "+shortRuns);
        for(int i=0;i<3;i++)if(ms[i]>0)s.append(String.format(Locale.US,
            "\n%s %.2f tok/s · JS %d/%d\nPIDs %d/6 · format %d/6 · both %d/6",
            NAMES[i],1000.0*intervals[i]/ms[i],passed[i],graded[i],semantic[i],format[i],exact[i]));
        return s.toString();
    }
}
