package com.thinkoff.tensorfold;

import org.json.*;
import java.util.*;
import java.util.regex.*;

/** Translate client-owned functions. This adapter has no access to phone tools or MCP credentials. */
final class AgentRpc {
    final JSONArray messages=new JSONArray(), tools=new JSONArray(), clientTools=new JSONArray();
    final Map<String,JSONObject> schemas=new LinkedHashMap<>();
    String prompt="",literal="";
    boolean history;
    static void require(boolean ok,String reason){
        if(!ok)throw new IllegalArgumentException(reason);
    }
    AgentRpc(JSONObject body)throws Exception{
        String mode=body.optString("tool_choice","auto");
        require(mode.equals("auto") || mode.equals("none"),"Use tool_choice auto or none.");
        if(body.has("tools") && !body.isNull("tools") && mode.equals("auto")){
            JSONArray list=body.getJSONArray("tools");
            for(int i=0;i<list.length();i++){
                JSONObject tool=list.getJSONObject(i),fn=tool.getJSONObject("function");
                String name=fn.getString("name");
                require("function".equals(tool.getString("type")) && name.matches("[a-zA-Z0-9_-]{1,64}")
                        && !name.equals("list_tools") && !name.equals("search_tools") && !schemas.containsKey(name),"Invalid or duplicate function.");
                JSONObject schema=fn.optJSONObject("parameters");
                schemas.put(name,schema==null?new JSONObject():schema);
                clientTools.put(tool);
            }
            if (clientTools.length() > 0) { tools.put(discoveryTool("list_tools")); tools.put(discoveryTool("search_tools")); }
        }
        Set<String> pending=new HashSet<>();
        JSONArray raw=body.getJSONArray("messages");
        boolean singleResult=false;
        for(int i=0;i<raw.length();i++){
            JSONObject m=raw.getJSONObject(i);
            String role=m.getString("role");
            if(role.equals("developer"))role="system";
            require(Arrays.asList("system","user","assistant","tool").contains(role),"Unsupported message role.");
            require(pending.isEmpty() || role.equals("tool"),"Missing tool result.");
            Object content=m.opt("content");
            StringBuilder text=new StringBuilder();
            if(content instanceof JSONArray){
                JSONArray parts=(JSONArray)content;
                for(int k=0;k<parts.length();k++){
                    JSONObject part=parts.getJSONObject(k);
                    require("text".equals(part.optString("type")),"Only text content is supported.");
                    text.append(part.getString("text"));
                }
            }else if(content instanceof String)text.append(content);
            else require(m.isNull("content") && role.equals("assistant"),"Missing text.");
            JSONObject msg=new JSONObject().put("role",role).put("content",text.toString());
            // Keep reasoning in its own field. The prompt renderer adds the explicit Qwen <think> frame;
            // never flatten this extension into assistant prose.
            if(role.equals("assistant") && m.opt("reasoning_content") instanceof String)
                msg.put("reasoning_content",m.getString("reasoning_content"));
            if(role.equals("user"))prompt=text.toString();
            if(role.equals("tool")){
                String id=m.getString("tool_call_id");
                require(pending.remove(id),"Unknown tool_call_id.");
                msg.put("tool_call_id",id);
                if(singleResult && i==raw.length()-1 && i==2 && "user".equals(raw.getJSONObject(0).optString("role")))
                    literal=LiveAnswer.afterTool(prompt,text.toString());
            }
            if(!m.isNull("tool_calls") && m.has("tool_calls")){
                require(role.equals("assistant"),"Expected assistant tool call.");
                JSONArray calls=m.getJSONArray("tool_calls");
                singleResult=calls.length()==1;
                for(int k=0;k<calls.length();k++){
                    JSONObject c=calls.getJSONObject(k),fn=c.getJSONObject("function");
                    require("function".equals(c.getString("type")) && pending.add(c.getString("id")),"Invalid tool call.");
                    if(fn.get("arguments") instanceof String)fn.put("arguments",new JSONObject(fn.getString("arguments")));
                    fn.getJSONObject("arguments");
                }
                if(calls.length()>0){msg.put("tool_calls",calls);history=true;}
            }
            messages.put(msg);
        }
        require(messages.length()>0 && pending.isEmpty() && Arrays.asList("user","tool").contains(messages.getJSONObject(messages.length()-1).getString("role")),"End with user text or matched tool results.");
        if(tools.length()>0)messages.getJSONObject(0).put("lab_tools",tools);
    }
    int policy(){
        if(!literal.isEmpty())return LiveAnswer.RESULT;
        if(messages.length()!=1)return CalloTurn.MAIN;
        int p=LiveAnswer.policy(prompt);
        if(tools.length()>0 && p!=LiveAnswer.LOCAL && p!=LiveAnswer.PATCH && p!=CalloTurn.CALLO)return CalloTurn.MAIN;
        return p;
    }
    static final Pattern CALL=Pattern.compile("(?s)<tool_call>\\s*<function=([A-Za-z0-9_.-]+)>(.*?)</function>\\s*</tool_call>");
    static final Pattern ARG=Pattern.compile("(?s)<parameter=([\\w.-]+)>(.*?)</parameter>");
    // Only complete, declared function calls. Malformed output remains inert text.
    JSONArray calls(String answer,boolean stream){
        JSONArray calls=new JSONArray();
        try{
            answer=Thoughts.answer(answer,true);
            Matcher m=CALL.matcher(answer);
            int at=0;
            while(m.find()){
                if(!answer.substring(at,m.start()).trim().isEmpty())return null;
                String name=m.group(1),body=m.group(2);
                JSONObject schema=schemas.get(name);
                if(schema==null && name.equals("list_tools"))schema=discoverySchema("list_tools");
                if(schema==null && name.equals("search_tools"))schema=discoverySchema("search_tools");
                if(schema==null)return null;
                JSONObject props=schema.optJSONObject("properties"),args=new JSONObject();
                Matcher p=ARG.matcher(body);
                int end=0;
                while(p.find()){
                    String key=p.group(1),v=p.group(2).trim();
                    if(!body.substring(end,p.start()).trim().isEmpty() || args.has(key))return null;
                    JSONObject field=props==null?null:props.optJSONObject(key);
                    String type=field==null?"string":field.optString("type","string");
                    if(field==null && !schema.optBoolean("additionalProperties",true))return null;
                    switch(type){
                        case "integer":args.put(key,Long.parseLong(v));break;
                        case "number":args.put(key,Double.parseDouble(v));break;
                        case "boolean":if(!v.equals("true")&&!v.equals("false"))return null;args.put(key,Boolean.parseBoolean(v));break;
                        case "object":args.put(key,new JSONObject(v));break;
                        case "array":args.put(key,new JSONArray(v));break;
                        default:args.put(key,v);
                    }
                    end=p.end();
                }
                if(!body.substring(end).trim().isEmpty())return null;
                JSONArray required=schema.optJSONArray("required");
                if(required!=null)for(int k=0;k<required.length();k++)if(!args.has(required.getString(k)))return null;
                JSONObject call=new JSONObject().put("id","call_"+UUID.randomUUID().toString().replace("-",""))
                    .put("type","function").put("function",new JSONObject().put("name",name).put("arguments",args.toString()));
                if(stream)call.put("index",calls.length());
                calls.put(call);
                at=m.end();
            }
            return calls.length()>0 && answer.substring(at).trim().isEmpty()?calls:null;
        }catch(Exception malformed){return null;}
    }

    boolean internalDiscovery(JSONArray calls) throws Exception {
        if(calls==null||calls.length()!=1)return false;
        String n=calls.getJSONObject(0).getJSONObject("function").getString("name");
        return n.equals("list_tools")||n.equals("search_tools");
    }

    String runDiscovery(String name, JSONObject args) throws Exception {
        StringBuilder out=new StringBuilder(name.equals("list_tools")?"Client MCP tools:\n":"Matching client MCP tools:\n");
        int count=0;
        for(int i=0;i<clientTools.length();i++){
            JSONObject fn=clientTools.getJSONObject(i).getJSONObject("function");
            String tool=fn.getString("name"), desc=fn.optString("description","");
            String server=serverName(tool);
            if(name.equals("list_tools")){
                String selected=args.optString("name","").trim();
                if(!selected.isEmpty()&&!selected.equalsIgnoreCase(server))continue;
            }else{
                String nf=args.optString("name","").trim(), df=args.optString("description","").trim();
                if(!nf.isEmpty()&&!glob(nf,tool))continue;
                if(!df.isEmpty()&&!glob(df,desc))continue;
            }
            JSONObject schema=fn.optJSONObject("parameters");
            JSONObject props=schema==null?null:schema.optJSONObject("properties");
            JSONArray req=schema==null?null:schema.optJSONArray("required");
            java.util.HashSet<String> needed=new java.util.HashSet<>();
            if(req!=null)for(int k=0;k<req.length();k++)needed.add(req.getString(k));
            out.append("- ").append(tool).append("\n  fields: ");
            if(props==null||props.length()==0)out.append("none");
            else{boolean first=true;for(java.util.Iterator<String> it=props.keys();it.hasNext();){String key=it.next();if(!first)out.append(", ");first=false;out.append(key);if(needed.contains(key))out.append(" (required)");}}
            out.append("\n  description: ").append(desc.replace('\n',' ').replace('\r',' ')).append('\n');
            count++;
        }
        if(count==0)out.append("No tools matched.\n");
        return out.toString();
    }

    private static String serverName(String tool){
        int namespaceEnd=tool.indexOf("__");
        if(namespaceEnd>0)return tool.substring(0,namespaceEnd);
        return "client";
    }
    private static boolean glob(String glob,String value){
        StringBuilder p=new StringBuilder("(?i)^\\Q");
        for(int i=0;i<glob.length();i++){char c=glob.charAt(i);if(c=='*')p.append("\\E.*\\Q");else if(c=='?')p.append("\\E.\\Q");else p.append(c);}
        p.append("\\E$");return value.matches(p.toString());
    }
    private static JSONObject discoverySchema(String name){
        try{
            JSONObject props=new JSONObject();
            if(name.equals("list_tools"))props.put("name",new JSONObject().put("type","string"));
            else props.put("name",new JSONObject().put("type","string")).put("description",new JSONObject().put("type","string"));
            return new JSONObject().put("type","object").put("properties",props);
        }catch(Exception impossible){throw new AssertionError(impossible);}
    }
    private static JSONObject discoveryTool(String name){
        try{return new JSONObject().put("type","function").put("function",new JSONObject().put("name",name)
            .put("description",name.equals("list_tools")?"List available MCP tools, optionally by MCP server name":"Search MCP tools with case-insensitive glob patterns")
            .put("parameters",discoverySchema(name)));}
        catch(Exception impossible){throw new AssertionError(impossible);}
    }
}
