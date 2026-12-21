package com.thinkoff.tensorfold;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.json.JSONObject;
import static com.thinkoff.tensorfold.PhoneLab.require;
import static com.thinkoff.tensorfold.CalloTurn.now;

/** Each policy gets its own evolving file. Only fixed expressions can enter the shell. */
final class SessionLab {
    final WorkLab work;
    final PhoneLab lab;
    SessionLab(WorkLab w){work=w;lab=w.lab;}
    static final String[][] TASKS={
        {"add twice b to a","a+b","a+2*b","2*a+b","a*b","17 11"},
        {"average rounded down","a+b","a+b/2","(a+b)/2","a*b/2","6 4"},
        {"square the sum","a*a+b*b","a*a+b","a+b*b","(a+b)*(a+b)","169 64"},
        {"subtract b then double","a-b","2*a-b","2*(a-b)","a-2*b","10 4"}
    };
    static String test(Path file,int id,int choice)throws Exception{
        String[] task=TASKS[id];
        String program="set -- "+task[5]+"\nfailed=0\nfor pair in 9:4 5:3; do\n"+
            " a=${pair%:*}; b=${pair#*:}; got=$(("+task[choice+1]+"))\n"+
            " echo a=$a b=$b got=$got expected=$1\n"+
            " if [ $got -ne $1 ]; then failed=$((failed+1)); fi; shift\ndone\necho tests=2 failed=$failed\n";
        Files.write(file,program.getBytes(StandardCharsets.UTF_8));
        Process p=new ProcessBuilder(new java.io.File("/system/bin/sh").exists()?"/system/bin/sh":"/bin/sh",file.toString()).redirectErrorStream(true).start();
        try{
            require(p.waitFor(3,TimeUnit.SECONDS) && p.exitValue()==0,"script failure");
            return new String(PhoneLab.read(p.getInputStream()),StandardCharsets.UTF_8).trim();
        }finally{p.destroy();}
    }
    void run()throws Exception{
        Path file=Files.createTempFile(lab.a.getCacheDir().toPath(),"repair",".sh");
        try(LoopMcp server=new LoopMcp()){
            server.report="";
            Remote remote=new Remote(server.url,"fixture-only");
            Remote.Operation read=remote.list().get(0);
            for(int round=0;round<5;round++){
                int arm=new int[]{2,0,4,1,3}[round];
                for(int id=0;id<4;id++){
                    lab.guard();
                    lab.progress("MCP · session "+(round+1)+"/5 · repair "+(id+1)+"/4");
                    String[] f=TASKS[id],opts={f[2],f[3],f[4]};
                    int threshold=arm==0?0:70+5*arm;
                    int before=lab.profile.sequence,thermal=lab.profile.thermal();
                    long start=now();
                    server.report=test(file,id,0);
                    String log=remote.invoke(read,"{}");
                    require(log.equals(server.report) && LiveAnswer.summary(log)>0,"initial report");
                    String state="Goal: "+f[0]+"\nCurrent: "+f[1]+"\n"+log;
                    String ask="Which replacement expression fixes the function?";
                    CalloTurn t=work.runner.session();
                    t.threshold=threshold/100.;
                    t.adaptive=true;
                    int pick=arm==0?-1:t.select(state,ask,opts);
                    boolean fallback=pick<0;
                    if(fallback){
                        String q=state+"\n"+ask+"\nA. "+opts[0]+"\nB. "+opts[1]+"\nC. "+opts[2]+"\nReply with one letter only.";
                        t.execute(q,work.chat(q,work.runner.system),CalloTurn.MAIN,b->{},true);
                        String a=ValueLab.clean(t.answer);
                        if(a.matches("[ABC]"))pick=a.charAt(0)-65;
                    }
                    server.report=test(file,id,pick+1);
                    String result=remote.invoke(read,"{}");
                    require(result.equals(server.report),"final report");
                    String verdict=arm==0?"":LiveAnswer.afterTool("Run tests and return only the failed count.",result);
                    if(verdict.isEmpty()){
                        String q=result+"\nHow many tests failed? Digits only.";
                        CalloTurn v=work.runner.session();
                        v.execute(q,work.chat(q,work.runner.system),CalloTurn.MAIN,b->{},true);
                        verdict=ValueLab.clean(v.answer);
                    }
                    lab.log("SESSION30 "+new JSONObject().put("ms",now()-start).put("threshold",threshold)
                        .put("id",id).put("start",before+1).put("end",lab.profile.sequence).put("thermal",thermal)
                        .put("pick",pick).put("fallback",fallback).put("fast",t.fast).put("scores",t.scores)
                        .put("result",result).put("verdict",verdict).put("cap",lab.replyLimit)
                        .put("passed",LiveAnswer.summary(result)==0 && "0".equals(verdict)));
                }
            }
            require(server.calls==40 && server.authenticated>=40,"MCP coverage");
        }finally{Files.deleteIfExists(file);}
    }
}
