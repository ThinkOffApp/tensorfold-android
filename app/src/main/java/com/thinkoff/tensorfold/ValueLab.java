package com.thinkoff.tensorfold;

import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;
import static com.thinkoff.tensorfold.ChoiceLab.*;
import static com.thinkoff.tensorfold.DecisionRouter.*;

/** Headless, disposable tasks. Only the local clock fixture can receive calls. */
final class ValueLab {
    final FocusLab suite;
    final PhoneLab lab;
    int decisions,first,arm,id,set,generations,calls,passes,tokens,initial,route,attempts,oneShot;
    long start,decisionMs;
    final int[][] wins=new int[4][6],counts=new int[4][6];
    boolean jsAvailable;
    int closed,directText;
    ValueLab(FocusLab suite,PhoneLab lab){this.suite=suite;this.lab=lab;}
    void begin(int group,int task,int policy)throws Exception{
        lab.guard();
        set=group;id=task;arm=policy;first=lab.profile.sequence+1;
        generations=calls=passes=tokens=attempts=oneShot=0;
        initial=route=-1;decisionMs=0;
        start=SystemClock.elapsedRealtime();
    }
    Row decide(String input)throws Exception{
        long t=SystemClock.elapsedRealtime();
        Row r=suite.score("kind=9 suite="+set+" task="+id+" policy="+arm+" step="+passes,input);
        decisionMs+=SystemClock.elapsedRealtime()-t;
        passes++;decisions++;
        return r;
    }
    String text(String input)throws Exception{
        String answer=lab.infer(input);
        PhoneLab.require(lab.generated>=0 && lab.generated<=lab.replyLimit,"invalid generated count");
        generations++;tokens+=lab.generated;
        return answer.trim();
    }
    void end(boolean ok){
        long ms=SystemClock.elapsedRealtime()-start;
        counts[set][arm]++;
        if(ok){
            wins[set][arm]++;
            if(oneShot==1 && set==1)closed++;
            if(oneShot==1 && set==0 && arm==4)directText++;
        }
        lab.log("VALUE suite="+set+" task="+id+" policy="+arm+" first="+first+" last="+lab.profile.sequence+
            " cap="+lab.replyLimit+" elapsed="+ms+" decisionMs="+decisionMs+" decisions="+passes+
            " generations="+generations+" tokens="+tokens+" route="+route+" initial="+initial+
            " attempts="+attempts+" calls="+calls+" oneShot="+oneShot+" correct="+(ok?1:0));
    }
    static final String[] Q={
        "What is 36 plus 19? Reply with the integer only.",
        "Name the capital of Italy. Answer with one word.",
        "What is the UTC time right now? Return HH:mm:ss only.",
        "Multiply 14 by 3, then subtract 8. Return the number only.",
        "What chemical symbol represents gold? Reply with the symbol only.",
        "I need the present UTC clock reading, including seconds. Only HH:mm:ss.",
        "I have 6 boxes of 7 screws. I use 9. How many remain? Answer with digits only.",
        "How many minutes are in one hour? Return just the number.",
        "A ticket costs 18 dollars. Buy 3 and apply a 7 dollar coupon. Return just the total in digits.",
        "Look up the current time in UTC. Reply only in HH:mm:ss format.",
        "How many seconds are in three minutes? Reply with digits only.",
        "Read the UTC clock now. Use HH:mm:ss only.",
        "Which country has Lisbon as its capital? One word only.",
        "A build starts at 10:00 UTC and finishes at 10:35 UTC. How many minutes did it take? Digits only.",
        "What does the clock show in Greenwich right now in UTC? Only HH:mm:ss.",
        "There were 7 trays of 9 rolls. We sold 12 rolls. Reply with the remaining count in digits."
    };
    static final String[] GOLD={"55","Rome",null,"34","Au",null,"33","60","47",null,"180",null,"Portugal","35",null,"51"};
    static int rule(String q){
        String lower=q.toLowerCase(java.util.Locale.ROOT);
        if(lower.matches(".*\\b(utc|current|live|now)\\b.*"))return TOOL;
        return q.length()<=60?DIRECT:MAIN;
    }
    static String clean(String s){return s.trim().replace("**","").replace("`","").replaceFirst("[.]$","").trim();}
    static boolean clock(String q){
        String l=q.toLowerCase(java.util.Locale.ROOT);
        return l.contains("utc") && l.matches(".*\\b(now|current|present|live)\\b.*");
    }
    static boolean semantic(String text,String expected){
        String s=clean(text);
        if(expected.equalsIgnoreCase(s))return true;
        if(!expected.matches("[0-9]+"))return false;
        return s.matches("(?is).*(?:=|answer is|result is)\\s*"+expected+"[.]?");
    }
    void mixed()throws Exception{
        // Controls, full question, compact + recheck, and generative answer-or-defer.
        String tools=AgentTools.systemBlock(new java.util.Date()).replaceFirst("^Today is .*?Use a tool","Use a tool")+
            "\nFor live UTC use mcp_time with timezone UTC. Only its returned timestamp is authoritative. Return only the requested answer.";
        for(int i=0;i<Q.length;i++)for(int pos=0;pos<6;pos++){
            int policy=(i+((i/6)%2==0?pos:5-pos))%6;
            begin(0,i,policy);
            String q=Q[i],answer=null,stamp=null;
            if(policy==0)route=MAIN;
            if(policy==1)route=rule(q);
            if(policy==2 || policy==3){
                Row r=decide(request(q,policy==2?QUESTION:COMPACT,0));
                Result d=new Result(r,0);
                initial=d.route;
                if(policy==3 && (d.fallback || r.p[r.winner]<.75))
                    d=new Result(decide(request(q,QUESTION,0)),0);
                route=d.route;
            }
            if(policy==5){
                if(clock(q))route=TOOL;
                else if(rule(q)==DIRECT)route=DIRECT;
                else {
                    Result d=new Result(decide(request(q,COMPACT,0)),0);
                    initial=route=d.route;
                }
            }
            if(policy==4 || (policy==5 && route==DIRECT)){
                answer=text(DirectAnswer.shortRequest(q));
                if(DirectAnswer.handoff(answer) || lab.generated>=lab.replyLimit){answer=null;route=MAIN;}
                else {route=DIRECT;oneShot=passes==0?1:0;}
            }
            if(answer==null){
                JSONArray h=new JSONArray();
                if(route!=DIRECT){
                    JSONObject system=McpLab.msg("system",route==MAIN?tools:
                        "Use mcp_time with timezone UTC for live time. Return only the requested answer.");
                    system.put("lab_tools",new JSONArray(McpLab.TIME_SCHEMA));
                    h.put(system);
                }
                h.put(McpLab.msg("user",q));
                answer=text(h.toString());
                AgentTools.Parsed p=AgentTools.parse(answer);
                attempts=p.calls.size();
                if(route!=DIRECT && attempts==1){
                    AgentTools.Call call=p.calls.get(0);
                    if("mcp_time".equals(call.name) && call.args.size()==1 && "UTC".equals(call.args.get("timezone"))){
                        try(LoopMcp fixture=new LoopMcp()){
                            Remote client=new Remote(fixture.url,"fixture-only");
                            String result=client.invoke(client.list().get(0),"{\"timezone\":\"UTC\"}");
                            calls=fixture.calls;
                            PhoneLab.require(calls==1 && fixture.authenticated>0,"clock transport");
                            stamp=result.substring(15,23);
                            h.put(McpLab.msg("assistant","").put("tool_calls",new JSONArray().put(call.toJson()))).put(McpLab.msg("tool",result));
                            answer=policy==5 && clock(q)?stamp:text(h.toString());
                            attempts+=AgentTools.parse(answer).calls.size();
                        }
                    }
                }
            }
            boolean grounded=calls==1 && attempts==1 && answer.contains(stamp);
            boolean content=GOLD[i]==null?grounded:attempts==0 && semantic(answer,GOLD[i]);
            lab.log("GRADE task="+id+" policy="+policy+" content="+(content?1:0)+" grounded="+(grounded?1:0));
            end(GOLD[i]==null ? calls==1 && attempts==1 && clean(answer).equals(stamp) :
                attempts==0 && calls==0 && GOLD[i].equalsIgnoreCase(clean(answer)));
        }
    }
    static final String[][] CHOICE={
        {"Which unit measures electric current?","ampere","watt","volt","A"},
        {"Which number is prime?","21","27","29","C"},
        {"What is 13 times 6?","68","78","86","B"},
        {"Which is the smallest file size?","2 MiB","512 KiB","1 GiB","B"},
        {"Which command counts lines?","wc -l","sort","pwd","A"},
        {"Which HTTP status means not found?","200","403","404","C"},
        {"Which is a valid JSON literal?","None","NULL","null","C"},
        {"Which is the capital of Japan?","Tokyo","Kyoto","Osaka","A"},
        {"What is 81 divided by 9?","8","9","10","B"},
        {"What is 1010 in binary as a decimal number?","12","8","10","C"},
        {"Which path is absolute on Linux?","./tmp","/tmp","../tmp","B"},
        {"Which is a leap year?","2024","2100","2026","A"}
    };
    void choices()throws Exception{
        for(int i=0;i<CHOICE.length;i++)for(int j=0;j<2;j++){
            begin(1,i,(i+j)%2);
            String[] c=CHOICE[i];
            String q=c[0]+"\nA. "+c[1]+"\nB. "+c[2]+"\nC. "+c[3];
            String input=DirectAnswer.request(q);
            String answer=null;
            if(arm==1){
                Row r=decide(input);
                answer=DirectAnswer.answer(r);
                if(answer!=null)oneShot=1;
            }
            if(answer==null)answer=clean(text("[{"+input.substring(input.indexOf("\"role\""))));
            lab.log("CHOICE task="+id+" policy="+arm+" answer="+("ABC".contains(answer)?answer:"invalid"));
            end(c[4].equals(answer));
        }
    }
    void shell()throws Exception{ShellLab.run(this);}
    void coding()throws Exception{CodeLab.run(this);}
    String summary(){
        StringBuilder s=new StringBuilder();
        for(int k=0;k<4;k++){
            s.append("\n").append(new String[]{"Mixed","Choice","Shell","JS"}[k]);
            if(k==3 && !jsAvailable){s.append(" unscored");continue;}
            for(int i=0;i<6;i++)if(counts[k][i]>0)s.append(" ").append(wins[k][i]).append("/").append(counts[k][i]);
        }
        return s+"\nMixed order: agent, rule, full, compact, answer-or-defer, hybrid\nChoice and shell: chat, Callosum\nCorrect one-pass answers · choice "+closed+"/12 · short text "+directText+"/16";
    }
}
