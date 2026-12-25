package com.thinkoff.tensorfold;

import androidx.javascriptengine.JavaScriptSandbox;
import androidx.javascriptengine.JavaScriptIsolate;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;
import org.json.JSONArray;
import org.json.JSONObject;

/** MultiPL-E HumanEval JS subset. Candidate sees inputs only in an isolated JS process. */
final class CodeLab {
    static String normalize(String text){
        String s=text.trim();
        if(s.startsWith("`function ") && s.endsWith("}`"))return s.substring(1,s.length()-1);
        return text;
    }
    static String script(JSONObject task,String output)throws Exception{
        String code=output.trim();
        int fence=code.indexOf("```");
        if(fence>=0){
            int start=code.indexOf('\n',fence),end=code.indexOf("```",start+1);
            if(start>=0)code=code.substring(start+1,end<0?code.length():end).trim();
        }
        String name=task.getString("name");
        if(!code.contains("function "+name))code=task.getString("prompt")+code;
        return "(()=>{\n"+code+"\nreturn JSON.stringify("+task.getJSONArray("inputs")+
            ".map(args=>"+name+"(...args)));\n})()";
    }
    static void run(ValueLab v)throws Exception{
        JSONArray tasks=new JSONArray(new String(PhoneLab.read(v.lab.a.getAssets().open("humaneval14.json")),StandardCharsets.UTF_8));
        boolean supported=JavaScriptSandbox.isSupported();
        v.lab.log("JS_SANDBOX available="+supported);
        v.jsAvailable=supported;
        v.lab.replyLimit=192;
        try(JavaScriptSandbox box=supported?JavaScriptSandbox.createConnectedInstanceAsync(v.lab.a.getApplicationContext()).get(10,TimeUnit.SECONDS):null){
            for(int i=0;i<tasks.length();i++){
                JSONObject task=tasks.getJSONObject(i);
                v.begin(3,task.getInt("id"),0);
                String output=v.text(new JSONArray().put(McpLab.msg("user","Complete the following JavaScript function. "+
                    "Return only the complete function definition, without markdown or tests.\n"+task.getString("prompt"))).toString());
                boolean ok=false;
                String status="unscored";
                if(box!=null){
                    try(JavaScriptIsolate iso=box.createIsolate()){
                        String result=iso.evaluateJavaScriptAsync(script(task,output)).get(3,TimeUnit.SECONDS);
                        ok=task.getJSONArray("expected").toString().equals(result);
                        status=ok?"pass":"wrong";
                    }catch(java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException e){
                        status=e.getClass().getSimpleName();
                    }
                }
                v.lab.log("HUMANEVAL task="+v.id+" status="+status+" tests="+task.getJSONArray("inputs").length());
                v.end(ok);
            }
        }finally{v.lab.replyLimit=96;}
    }
}
