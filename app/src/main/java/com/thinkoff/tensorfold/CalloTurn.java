package com.thinkoff.tensorfold;

import android.content.Context;
import com.thinkoff.tensorfold.ChatOptions.Callo;
import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;
import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** LocalFrontier policy around upstream Callo. Only the main agent can act. */
public final class CalloTurn {
    static final String REASON="callo_reason";
    static final String PREF="callo_turns";
    static final int MAIN=0, CALLO=1, SHORT=2, CODE_STOP=3;
    static final Pattern ABC=Pattern.compile("([^\\n]+)\\nA\\. ([^\\n]+)\\nB\\. ([^\\n]+)\\nC\\. ([^\\n]+)\\n(?:Reply|Answer) with (?:one |the )?letter only[.]?",Pattern.CASE_INSENSITIVE);
    static final Pattern CODE=Pattern.compile("(?is)^\\s*```(?:javascript|js)?[ \\t]*\\r?\\n(.*?)\\r?\\n[ \\t]*```");
    static final Pattern ACTION=Pattern.compile("(?i)\\b(?:today|tomorrow|now|live|latest|current|time|weather|search|look up|open|call|send|set|alarm|timer|calendar|remind|schedule|location|phone|save|delete|create|run|execute|write|explain|compare|plan|price|stock|translate|medical|dose|money)\\b");

    static boolean eligible(String q){
        if(q==null || q.isEmpty() || q.length()>180 || q.contains("<") || q.contains(">"))return false;
        if(ABC.matcher(q).matches())return true;
        return q.length()<=120 && !q.contains("\n") && !ACTION.matcher(q).find()
                && q.matches("(?i)^(?:what|which|who|where|how many|name|calculate|add|subtract|multiply|divide|is|does|[0-9]).*");
    }

    static boolean codeOnly(String q){
        if(q==null)return false;
        String l=q.toLowerCase(Locale.ROOT);
        return l.contains("javascript") && l.contains("function") &&
                (l.contains("only the complete function") || l.contains("only the function") || l.contains("code only"));
    }

    // Stop at the closing outer brace only for a simple, single declaration.
    // Ambiguous syntax (regex, comments or templates) waits for a fence or EOS.
    static String bareFunction(String s){
        String t=s.trim();
        if(!t.matches("(?s)^function\\s+[a-zA-Z_$][\\w$]*\\s*\\([\\w, $]*\\)\\s*\\{.*"))return null;
        int depth=0;
        char quote=0;
        for(int i=t.indexOf('{');i<t.length();i++){
            char c=t.charAt(i);
            if(quote!=0){
                if(c=='\\')i++;
                else if(c==quote)quote=0;
            }else if(c=='"' || c=='\'')quote=c;
            else if(c=='`' || c=='/')return null;
            else if(c=='{')depth++;
            else if(c=='}' && --depth==0)return t.substring(0,i+1);
        }
        return null;
    }

    static String completeCode(String s){
        if(s.trim().startsWith("function "))return bareFunction(s);
        Matcher m=CODE.matcher(s);
        if(!m.find())return null;
        String body=m.group(1).trim();
        if(!body.startsWith("function ") || !body.endsWith("}") || !body.contains("{"))return null;
        return s.substring(0,m.end());
    }

    static final class Capture implements EngineBridge.Stream {
        final boolean code, brief;
        final EngineBridge.Stream display;
        int count;
        String text="",stop="eos";
        Capture(boolean code,boolean brief,EngineBridge.Stream display){
            this.code=code;this.brief=brief;this.display=display;
        }
        public void token(byte[] bytes){
            if(!stop.equals("eos"))return;
            count++;
            text=new String(bytes,StandardCharsets.UTF_8);
            String done=code && text.contains("}")?completeCode(text):null;
            if(done!=null){text=done;stop=done.endsWith("}")?"brace":"fence";}
            else if(brief && (DirectAnswer.handoff(text) && !text.trim().isEmpty() ||
                    text.trim().contains("\n") || text.contains("```"))){stop="defer";}
            if(!stop.equals("eos"))EngineBridge.finishOutput();
            if(display!=null)display.token(done==null?bytes:text.getBytes(StandardCharsets.UTF_8));
        }
    }

    interface Backend {void run(String input,Capture capture)throws Exception;}
    final Context context;
    final Backend backend;
    final int cap;
    final BooleanSupplier cancelled;
    long decisionMs,shortMs,mainMs,firstVisible=-1,start;
    boolean adaptive;
    JSONObject fast;
    int calls,tokens,shortTokens,budget;
    String path="main",stop="eos",answer="";
    JSONObject scores;
    final ChatOptions options;
    CalloTurn(Context context,int cap,Backend backend,BooleanSupplier cancelled){
        this(context,cap,backend,cancelled,context==null?new ChatOptions():ChatOptions.read(EngineSetup.prefs(context)));
    }
    CalloTurn(Context context,int cap,Backend backend,BooleanSupplier cancelled,ChatOptions options){
        this.context=context;this.cap=cap;this.backend=backend;this.cancelled=cancelled;
        this.options=options;
        threshold=options.get(Callo.RETRY)/100.0;
    }
    static long now(){return System.nanoTime()/1000000L;}
    static synchronized PyObject module(Context c){
        if(!Python.isStarted())Python.start(new AndroidPlatform(c.getApplicationContext()));
        return Python.getInstance().getModule("phone_callo");
    }
    public static final class Signal {
        volatile EngineRuns.Run active;
        volatile boolean cancelled;
        public boolean is_set(){return cancelled;}
        void cancel(){EngineBridge.cancel(this);}
    }
    public boolean is_set(){return cancelled.getAsBoolean();}
    boolean allowInterrupt;
    String interruptedAt="";
    long interruptMs;
    public String urgent(String json)throws Exception{
        check();
        if(!allowInterrupt || budget!=0)return "";
        long start=now();
        long id=EngineBridge.offer(EngineSetup.modelPath(context),json.getBytes(StandardCharsets.UTF_8));
        if(id==0)return "";
        try{
            while(true){
                check();
                byte[] response=LabProfile.poll(id);
                if(response!=null){
                    check();
                    if(response.length==0)return "";
                    interruptedAt=Character.toString((char)response[0]);
                    interruptMs=now()-start;
                    return new String(response,1,response.length-1,StandardCharsets.UTF_8);
                }
                if(now()-start>=45000)throw new java.util.concurrent.TimeoutException("priority decision");
                Thread.sleep(5);
            }
        }finally{LabProfile.withdraw(id);}
    }
    void check(){
        if(cancelled.getAsBoolean())throw new java.util.concurrent.CancellationException();
    }
    static final class Agent implements AutoCloseable {
        final PyObject lease;
        final int slot;
        Agent(Context context,String input){
            lease=module(context).callAttr("agent",input,EngineBridge.current());
            slot=lease.callAttr("__enter__").toInt();
        }
        public void close(){lease.callAttr("__exit__",null,null,null);}
    }
    void invoke(String input,Capture capture)throws Exception{
        check();calls++;
        if(context==null || input.startsWith("[{\"lab_choice\"") || path.equals("error_main")){
            backend.run(input,capture);
        }else{
            try(Agent agent=new Agent(context,input)){check();backend.run(input,capture);}
        }
        check();
        if(capture.count==0)throw new IllegalStateException("empty engine response");
    }
    // Called synchronously from the embedded Python ForwardScorer on this worker.
    public String forward(String json)throws Exception{
        return think(json,0);
    }
    public String think(String json,int limit)throws Exception{
        if(limit < -1 || limit > 32)throw new IllegalArgumentException("budget");
        if(!json.startsWith("[{"))throw new IllegalArgumentException("missing Callo prompt");
        Capture capture=new Capture(false,false,null);
        invoke("[{\"lab_choice\":true,\"calloForward\":true,\"calloBudget\":"+limit+",\"variant\":"+(limit==0?1:0)+",\"threshold\":14,\"cut\":59,"+
                json.substring(2),capture);
        if(!capture.text.startsWith("CALLO "))throw new IllegalStateException("missing native log probabilities");
        return capture.text;
    }
    private int validWinner(JSONObject row)throws Exception{
        String choice=row.getString("choice");
        int i="ABC".indexOf(choice);
        if(choice.length()!=1 || i<0 || row.getInt("passes")!=1 || row.getInt("top")!=32+i ||
                row.getDouble("mass")<options.get(Callo.MASS)/100.0)return -1;
        return i;
    }
    interface Scorer {String read(String state,String question,String criteria)throws Exception;}
    Scorer scorer=(state,question,criteria)->moduleForTurn().callAttr("decide",this,state,question,criteria,budget,this,allowInterrupt).toString();
    private PyObject moduleForTurn(){return module(context);}

    int decide(String q,Matcher choice)throws Exception{
        String[] labels=choice==null?DecisionRouter.OPTIONS:new String[]{choice.group(2),choice.group(3),choice.group(4)};
        return score(choice==null?q:choice.group(1),choice==null?DecisionRouter.QUESTION_TEXT:"",labels);
    }
    int score(String state,String question,String[] labels)throws Exception{
        return score(state,question,labels,Callo.ACCEPT);
    }
    private int score(String state,String question,String[] labels,Callo floor)throws Exception{
        long t=now();
        String criteria=new JSONObject().put("A",labels[0]).put("B",labels[1]).put("C",labels[2]).toString();
        try{
            String json=scorer.read(state,question,criteria);
            scores=new JSONObject(json);
            int i=validWinner(scores);
            return i>=0 && scores.getJSONArray("probs").getDouble(i)>=options.get(floor)/100.0 ? i : -1;
        }finally{decisionMs=now()-t;}
    }
    double threshold;
    int select(String state,String ask,String[] labels)throws Exception{
        return select(state,ask,labels,false);
    }
    int select(String state,String ask,String[] labels,boolean patch)throws Exception{
        check();
        String input=LiveAnswer.condense(state);
        Callo floor=patch?Callo.PATCH:Callo.ACCEPT;
        int selected=score(input,ask,labels,floor);
        if(adaptive && (selected<0 || scores.getJSONArray("probs").getDouble(selected)<threshold)
                && scores.optInt("tokens",0)<=options.get(Callo.LIMIT)){
            check();
            fast=scores;
            long first=decisionMs;
            budget=options.get(Callo.BUDGET);
            int initial=selected;
            selected=score(input,ask,labels,floor);
            // A matching retry can only relax confidence, never the validity checks.
            if(initial>=0 && selected<0 && validWinner(scores)==initial)selected=initial;
            decisionMs+=first;
        }
        check();
        return selected;
    }
    void execute(String q,String main,int policy,EngineBridge.Stream sink,boolean strict)throws Exception{
        start=now();
        EngineBridge.Stream visible=bytes->{if(firstVisible<0)firstVisible=now()-start;sink.token(bytes);};
        check();
        if(policy==LiveAnswer.LOCAL || policy==LiveAnswer.RESULT){
            answer=policy==LiveAnswer.RESULT?q:LiveAnswer.local(q);
            if(!answer.isEmpty()){path="literal";visible.token(answer.getBytes(StandardCharsets.UTF_8));return;}
            policy=MAIN;
        }
        if(policy==LiveAnswer.CODE){
            main=LiveAnswer.code(q);
            policy=CODE_STOP;
        }
        boolean recover=policy==LiveAnswer.COUNT;
        if(recover || policy==LiveAnswer.PATCH){
            try{
                if(recover){
                    String state=LiveAnswer.state(q);
                    String[] labels=LiveAnswer.options(state);
                    int i=select(state,"Which expression computes the requested quantity?",labels);
                    if(i>=0)answer=QuickAnswer.expression(q,labels[i]);
                    path="selection";
                }else{
                    Matcher m=LiveAnswer.PATCHES.matcher(LiveAnswer.condense(q));
                    if(m.matches()){
                        int i=select(m.group(1),m.group(2),new String[]{m.group(3),m.group(4),m.group(5)},true);
                        if(i>=0)answer="ABC".substring(i,i+1);
                        path="patch";
                    }
                }
            }catch(Exception | LinkageError e){
                check();
                if(strict)throw e;
                answer="";
            }
            check();
            if(!answer.isEmpty()){visible.token(answer.getBytes(StandardCharsets.UTF_8));return;}
            path="abstain";
            policy=recover?QuickAnswer.EXPRESSION:MAIN;
        }
        boolean compact=policy==QuickAnswer.COMPACT || policy==QuickAnswer.EXPRESSION;
        boolean binary=policy==QuickAnswer.YESNO;
        boolean brief=policy==SHORT || compact;
        if(binary){q=QuickAnswer.binary(q);policy=CALLO;}
        if(policy==CALLO){
            Matcher choice=ABC.matcher(q);
            boolean abc=choice.matches();
            try{
                int selected=decide(q,abc?choice:null);
                if(abc && adaptive && (selected<0 || scores.getJSONArray("probs").getDouble(selected)<threshold)){
                    fast=scores;
                    long first=decisionMs;
                    budget=options.get(Callo.CHOICE);
                    selected=decide(q,choice);
                    decisionMs+=first;
                }
                if(abc && selected>=0 && !(binary && selected==2)){
                    path=binary?"binary":"choice";answer=binary?(selected==0?"Yes":"No"):"ABC".substring(selected,selected+1);
                    check();visible.token(answer.getBytes(StandardCharsets.UTF_8));return;
                }
                brief=!abc && selected==0;
                path=selected<0 || binary?"abstain":selected==2?"tool_main":"routed_main";
            }catch(Exception | LinkageError e){
                check();
                if(strict)throw e;
                path="error_main";
                if(context!=null)android.util.Log.w("LocalFrontier","Callo unavailable, using main chat: "+e.getClass().getSimpleName());
            }
        }
        if(brief){
            long t=now();
            Capture shortReply=new Capture(false,true,null);
            invoke(compact?QuickAnswer.request(recover?LiveAnswer.state(q):q,policy):DirectAnswer.shortRequest(q),shortReply);
            shortMs=now()-t;shortTokens=shortReply.count;
            String s=shortReply.text.trim();
            if(recover)s=s.replaceFirst(" *= *-?[0-9]+[.]?$","");
            if(compact)s=QuickAnswer.validate(q,policy,s);
            if(shortReply.stop.equals("eos") && shortTokens<cap && !DirectAnswer.handoff(s)
                    && !s.contains("\n") && !s.contains("\uFFFD") && !s.contains("function=")){
                path=policy==QuickAnswer.EXPRESSION?"expression":compact?"compact":"direct";answer=s;tokens=shortTokens;
                visible.token(s.getBytes(StandardCharsets.UTF_8));return;
            }
            path="deferred_main";
        }
        Capture full=new Capture(policy==CODE_STOP,false,visible);
        long t=now();
        invoke(main,full);
        mainMs=now()-t;tokens=full.count+shortTokens;answer=full.text;
        stop=full.count>=cap && full.stop.equals("eos")?"cap":full.stop;
    }
}
