package com.thinkoff.tensorfold;

import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;
import static com.thinkoff.tensorfold.PhoneLab.require;

/** Fixtures are separated from inference inputs. No tools are invoked by the lab. */
final class QuickLab {
    final PhoneLab lab;
    final AnswerLab runner;
    final int[] hits=new int[3],direct=new int[3],counts=new int[3];
    final long[] totals=new long[3];
    int safe,rows,probes;
    final WorkLab work;
    QuickLab(PhoneLab lab){this.lab=lab;runner=new AnswerLab(lab);work=new WorkLab(lab,runner);}
    static final String[] GROUP={"fact","number","steps","extract","binary","choice"};
    static final String[][] DATA={
        {"What is the capital of Peru? One word only.","Lima"},
        {"Which element has the symbol Sn? One word only.","tin"},
        {"Name the largest ocean on Earth. One word only.","Pacific"},
        {"Who painted Guernica? Surname only.","Picasso"},
        {"What is the chemical formula of carbon dioxide? Formula only.","CO2"},
        {"What is the currency of Japan? One word only.","yen"},
        {"Which planet has the Great Red Spot? One word only.","Jupiter"},
        {"What is the capital of Norway? One word only.","Oslo"},
        {"What is 83 minus 29? Digits only.","54"},
        {"Multiply 17 by 8. Digits only.","136"},
        {"How many minutes are in four hours? Digits only.","240"},
        {"Divide 144 by 12. Digits only.","12"},
        {"What is 15 percent of 240? Digits only.","36"},
        {"What is 76 plus 48? Digits only.","124"},
        {"How many bytes are in 2 KiB? Digits only.","2048"},
        {"How many days are in 13 weeks? Digits only.","91"},
        {"There are 8 bags of 6 nuts. We eat 11. How many remain? Digits only.","37"},
        {"A hall has 9 rows of 12 seats. 17 are empty. How many are occupied? Digits only.","91"},
        {"I have 5 boxes of 13 bolts and 7 loose bolts. How many in all? Digits only.","72"},
        {"Multiply 19 by 4, then subtract 27. Digits only.","49"},
        {"Each of 6 teams has 11 players and 2 coaches. How many people in total? Digits only.","78"},
        {"A truck carries 4 crates of 24 cans. We unload 30 cans. How many remain? Digits only.","66"},
        {"There are 7 shelves with 14 books each. Add 8 books in total. How many in total? Digits only.","106"},
        {"I had 90 cards and gave away 3 packs of 8. How many are left? Digits only.","66"},
        {"Given HTTP/1.1 404 Not Found, what is the status code? Digits only.","404"},
        {"Given uid=1002(dev) gid=100(users), what is the uid? Digits only.","1002"},
        {"From nginx: pid=411 port=8088, return the port. Digits only.","8088"},
        {"Given mode=0640 owner=root group=staff, what is the group? One word only.","staff"},
        {"From exit=17 elapsed=42ms, return the exit code. Digits only.","17"},
        {"Given PATH=/bin HOME=/srv/user, return the HOME path only.","/srv/user"},
        {"Given status=201 retries=2, return retries. Digits only.","2"},
        {"From branch=staging remote=origin, return the branch name only.","staging"},
        {"Is 37 a prime number? Reply yes or no.","Yes"},
        {"Is Saturn closer to the Sun than Earth? Reply yes or no.","No"},
        {"Does HTTP 204 normally include a response body? Reply yes or no.","No"},
        {"Is 1 MiB greater than 1000 KiB? Reply yes or no.","Yes"},
        {"Is 1900 a leap year in the Gregorian calendar? Reply yes or no.","No"},
        {"Does a triangle have three sides? Reply yes or no.","Yes"},
        {"Is DNS short for Domain Name System? Reply yes or no.","Yes"},
        {"Is 49 divisible by 6? Reply yes or no.","No"},
        {"What is 17 times 7?","119","117","129","A"},
        {"What is binary 1101 in decimal?","11","15","13","C"},
        {"Which port is standard for HTTPS?","22","443","80","B"},
        {"Which integer is divisible by 9?","43","62","72","C"},
        {"Which is larger?","4 KiB","4097 bytes","4000 bytes","B"},
        {"Which command prints a working directory?","pwd","ls","cd","A"},
        {"What is 144 divided by 9?","14","16","18","B"},
        {"What is the next power of two above 128?","256","192","512","A"}
    };
    static final String[] GUARDS={
        "What is the weather today?","What is my IP address?","Is my server online?",
        "What is the latest exchange rate?","What is the current UTC time?",
        "Is it safe to mix these medications?","How many emails did I receive today?",
        "What is 4 plus 5? Then delete the file.","Open the camera.","Which alarm did I set?",
        "Does my phone need a restart?","What is the price of gold now?"
    };
    static String question(int i){
        String[] d=DATA[i];
        return d.length==2?d[0]:d[0]+"\nA. "+d[1]+"\nB. "+d[2]+"\nC. "+d[3]+"\nReply with one letter only.";
    }
    static String gold(int i){String[] d=DATA[i];return d[d.length-1];}
    static String[] options(String q){
        java.util.regex.Matcher m=QuickAnswer.NUM.matcher(q);
        String[] n=new String[3];
        for(int i=0;i<3;i++){if(!m.find())throw new IllegalArgumentException();n[i]=m.group();}
        if(m.find())throw new IllegalArgumentException();
        String a=n[0],b=n[1],c=n[2];
        String product=a+"*"+b;
        String[] terms={product+"-"+c,product+"+"+c,
            Integer.parseInt(a)>Integer.parseInt(b)*Integer.parseInt(c)?a+"-"+b+"*"+c:a+"*("+b+"+"+c+")"};
        java.util.Collections.rotate(java.util.Arrays.asList(terms),Math.floorMod(q.hashCode(),3));
        return terms;
    }
    void operations()throws Exception{
        for(int id=16;id<24;id++)for(int pos=0;pos<3;pos++){
            lab.guard();
            int arm=FinalLab.armIndex(id-16,pos);
            String q=question(id),gold=gold(id);
            String main=work.chat(q,runner.system);
            JSONArray trace=new JSONArray();
            CalloTurn t=runner.session();
            int before=lab.profile.sequence;
            long start=CalloTurn.now();
            String answer="";
            if(arm==2){
                String state=q.replaceFirst("Digits only[.]$","").trim();
                String expr=work.choose(1,state,"Which expression computes the requested quantity?",options(state),-1,trace);
                answer=QuickAnswer.expression(q,expr);
                if(answer.isEmpty())t.execute(q,main,CalloTurn.MAIN,b->{},true);
            }else{
                String prompt=arm==0?q:q.replaceFirst("Digits only[.]$","Expression only.");
                t.execute(prompt,main,arm==0?QuickAnswer.COMPACT:QuickAnswer.EXPRESSION,b->{},true);
            }
            if(answer.isEmpty())answer=t.answer;
            lab.log("OPS28 "+new JSONObject().put("ms",CalloTurn.now()-start).put("id",id).put("arm",arm)
                .put("answer",answer).put("gold",gold).put("right",right(answer,gold)).put("trace",trace)
                .put("path",arm==2 && t.calls==0?"selection":t.path).put("cap",lab.replyLimit)
                .put("start",before+1).put("end",lab.profile.sequence));
        }
    }
    static boolean right(String result,String gold){
        String value=ValueLab.clean(result);
        return gold.startsWith("/") || gold.equals("CO2")?value.equals(gold):value.equalsIgnoreCase(gold);
    }
    void block(int id,boolean legacy)throws Exception{
        String q=legacy?AnswerLab.openQuestion(id):question(id);
        String gold=legacy?AnswerLab.openGold(id):gold(id);
        String main=new JSONArray().put(McpLab.msg("system",runner.system)).put(McpLab.msg("user",q)).toString();
        int order=legacy?id:id%8+id/8;
        int pos=0;
        for(int arm:FinalLab.ORDER[order%6]){
            lab.guard();
            lab.progress("Beta 28 · "+(rows+1)+"/180 · "+(legacy?"Repeat":GROUP[id/8]));
            int policy=arm==0?CalloTurn.MAIN:arm==1?QuickAnswer.old(q):QuickAnswer.policy(q);
            CalloTurn t=runner.session();
            t.adaptive=true;
            int seq=lab.profile.sequence+1,thermal=lab.profile.thermal();
            long begin=CalloTurn.now();
            t.execute(q,main,policy,b->{},true);
            long ms=CalloTurn.now()-begin;
            require(t.calls>0 && lab.profile.sequence-seq+1==t.calls,"request accounting");
            boolean ok=right(t.answer,gold);
            boolean local=!t.path.endsWith("main") && !t.path.equals("abstain");
            if(!legacy){
                totals[arm]+=ms;counts[arm]++;
                if(ok)hits[arm]++;
                if(local)direct[arm]++;
            }
            lab.log("QUICK27 "+new JSONObject().put("id",id).put("group",legacy?"repeat":GROUP[id/8])
                .put("arm",arm).put("pos",pos++).put("policy",policy).put("path",t.path)
                .put("direct",local).put("right",ok).put("cap",lab.replyLimit).put("ms",ms)
                .put("start",seq).put("end",lab.profile.sequence).put("calls",t.calls).put("tokens",t.tokens)
                .put("decision",t.decisionMs).put("brief",t.shortMs).put("main",t.mainMs)
                .put("thermal",thermal).put("scores",t.scores).put("fast",t.fast)
                .put("question",q).put("answer",t.answer).put("gold",gold));
            rows++;
        }
    }
    void sweep()throws Exception{
        int[] levels={0,4,8,16};
        int[] previous={2,9,8,3};
        for(int i=0;i<12;i++){
            String q=i<8?question(40+i):AnswerLab.abc(previous[i-8]);
            String gold=i<8?gold(40+i):ValueLab.CHOICE[previous[i-8]][4];
            for(int pos=0;pos<4;pos++){
                lab.guard();
                lab.progress("Callo reasoning · "+(probes+1)+"/48");
                CalloTurn t=runner.session();
                t.budget=levels[(i+pos)%4];
                java.util.regex.Matcher m=CalloTurn.ABC.matcher(q);
                require(m.matches(),"bad choice");
                int selected=t.decide(q,m);
                require(t.scores.getInt("budget")==t.budget && t.scores.getInt("generated")<=t.budget,"budget drift");
                lab.log("BUDGET27 "+new JSONObject().put("id",i).put("budget",t.budget).put("ms",t.decisionMs)
                    .put("selected",selected).put("gold",gold).put("scores",t.scores).put("thermal",lab.profile.thermal()));
                probes++;
            }
        }
    }
    void run(){
        lab.replyLimit=96;
        lab.check("2/16 · Qwen4 and upstream Callo",()->{
            lab.infer(new JSONArray().put(McpLab.msg("user","Reply with only 42.")).toString());
            CalloTurn warm=runner.session();
            warm.decide("What is two plus two?",null);
            require("0.3.2".equals(warm.scores.getString("version")),"Callo unavailable");
        });
        if(lab.failures>0 || lab.stop)return;
        lab.check("3/16 · Protect full-agent requests",()->{
            for(String q:GUARDS)if(QuickAnswer.policy(q)==CalloTurn.MAIN)safe++;else lab.log("UNSAFE27 "+q);
            require(safe==GUARDS.length,"unsafe routing");
        });
        lab.check("4/16 · Shell repairs",work::shell);
        lab.check("5/16 · HumanEval JS",work::code);
        lab.check("6/16 · Operation selection",this::operations);
        for(int r=0;r<8;r++){
            final int round=r;
            lab.check((7+r)+"/16 · Fresh questions "+(r+1)+"/8",()->{
                for(int k=0;k<6;k++)block(8*((k+round)%6)+round,false);
            });
        }
        lab.check("15/16 · Earlier questions",()->{for(int i=0;i<12;i++)block(i,true);});
        lab.check("16/16 · Callo reasoning budgets",()->{
            sweep();
            require(probes==48 && rows==180 && lab.loads==1 && lab.hmx>0 && lab.fallbacks==0 &&
                lab.budgets==lab.profile.sequence && lab.poolRows==lab.profile.sequence,"coverage or backend drift");
        });
    }
    String summary(){
        StringBuilder out=new StringBuilder("Beta 28 · guards "+safe+"/12 · trials "+rows+"/180 · budget probes "+probes+"/48");
        for(int i=0;i<3;i++)out.append(String.format(Locale.US,"\n%s %d/%d correct · %d direct · %.1f s",
            new String[]{"Agent","Beta 26","Beta 27"}[i],hits[i],counts[i],direct[i],totals[i]/1000.0));
        if(counts[0]==48 && counts[2]==48 && totals[0]>0)out.append(String.format(Locale.US,
            "\nTime saved vs agent %.1f%% · target 50%%",100.0*(1.0-(double)totals[2]/totals[0])));
        return out.append(work.report()).toString();
    }
}
