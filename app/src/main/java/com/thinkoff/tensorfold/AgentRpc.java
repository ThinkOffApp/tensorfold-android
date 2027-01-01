package com.thinkoff.tensorfold;

import org.json.*;
import java.util.*;

/**
 * Adapts an OpenAI-compatible request to the local engine and discovery tools.
 * Client functions are returned to the caller as grouped calls. Private
 * discovery calls are resolved inside the adapter and never exposed as client
 * functions.
 */
final class AgentRpc {
    final JSONArray messages=new JSONArray(), tools=new JSONArray(), clientTools=new JSONArray();
    final Map<String,JSONObject> schemas=new LinkedHashMap<>();
    String prompt="",literal="";
    boolean history;
    private String listName, searchName;

    private String unusedName(String name) {
        while (schemas.containsKey(name)) name = "_" + name;
        return name;
    }

    boolean lookup(String name) {
        return name.equals(listName) || name.equals(searchName);
    }
    static void require(boolean ok,String reason){
        if(!ok)throw new IllegalArgumentException(reason);
    }
    final ConnectTools client;
    static final List<String> EFFORTS = Collections.unmodifiableList(Arrays.asList("off","low","high","xhigh"));
    final String effort;
    final Boolean enableThinking;
    private final boolean addedCoderPrompt;
    private ConnectTools discovery;

    AgentRpc(JSONObject body) throws Exception {
        this(body, false);
    }

    /** Explicit caller instructions, including an empty system message, own the prompt. */
    private static boolean needsCoderPrompt(JSONObject body, JSONArray raw) throws JSONException {
        if (body.has("use_default_system_prompt")) {
            require(body.get("use_default_system_prompt") instanceof Boolean,
                    "use_default_system_prompt must be boolean.");
            if (!body.getBoolean("use_default_system_prompt")) return false;
        }
        for (int i = 0; i < raw.length(); i++) {
            String role = raw.getJSONObject(i).getString("role");
            if ("system".equals(role) || "developer".equals(role)) return false;
        }
        return true;
    }

    AgentRpc(JSONObject body, boolean coder) throws Exception {
        client = new ConnectTools(body);
        String requested = body.isNull("reasoning_effort") ? null : body.getString("reasoning_effort");
        if (requested != null && !EFFORTS.contains(requested))
            throw new IllegalArgumentException("reasoning_effort must be off, low, high or xhigh.");
        effort = requested;
        Object toggle = body.opt("enable_thinking");
        if (!body.isNull("enable_thinking") && !(toggle instanceof Boolean))
            throw new IllegalArgumentException("enable_thinking must be boolean.");
        enableThinking = toggle instanceof Boolean ? (Boolean) toggle : null;
        if (enableThinking != null && effort != null && enableThinking == "off".equals(effort))
            throw new IllegalArgumentException("Conflicting thinking settings.");
        JSONArray list = client.definitions();
        for (int i = 0; i < list.length(); i++) {
            JSONObject tool = list.getJSONObject(i), fn = tool.getJSONObject("function");
            JSONObject schema = fn.optJSONObject("parameters");
            schemas.put(fn.getString("name"), schema == null ? new JSONObject() : schema);
            clientTools.put(tool);
        }
        if (client.enabled()) {
            listName = unusedName("list_tools");
            searchName = unusedName("search_tools");
            tools.put(discoveryTool(listName));
            tools.put(discoveryTool(searchName));
            discovery = new ConnectTools(new JSONObject().put("tools", tools).put("parallel_tool_calls", client.parallel));
        }
        Set<String> pending=new HashSet<>();
        JSONArray raw=body.getJSONArray("messages");
        addedCoderPrompt = coder && needsCoderPrompt(body, raw);
        if (addedCoderPrompt) {
            messages.put(new JSONObject().put("role", "system")
                    .put("content", SystemText.coderInstruction("Qwen4", client.enabled())));
        }
        boolean singleResult=false;
        Map<String, Integer> positions = new LinkedHashMap<>();
        for(int i=0;i<raw.length();i++){
            JSONObject m=raw.getJSONObject(i);
            String role=m.getString("role");
            if(role.equals("developer"))role="system";
            require(Arrays.asList("system","user","assistant","tool").contains(role),"Unsupported message role.");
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
            require(role.equals("assistant") || m.isNull("tool_calls"), "Expected assistant tool call.");
            ConnectTools.history(m, msg, pending);
            if (msg.has("tool_calls")) {
                history = true;
                JSONArray calls = msg.getJSONArray("tool_calls");
                singleResult = calls.length() == 1;
                for (int k = 0; k < calls.length(); k++)
                    positions.put(calls.getJSONObject(k).getString("id"), messages.length() + 1 + k);
            }
            if (role.equals("tool") && singleResult && i == raw.length()-1 && i == 2
                    && "user".equals(raw.getJSONObject(0).optString("role")))
                literal = LiveAnswer.afterTool(prompt, text.toString());
            // The native template can omit IDs. Restore call order even if the client sends completion order.
            if (role.equals("tool")) messages.put(positions.remove(msg.getString("tool_call_id")), msg);
            else messages.put(msg);
        }
        require(messages.length()>0 && pending.isEmpty() && Arrays.asList("user","tool").contains(messages.getJSONObject(messages.length()-1).getString("role")),"End with user text or matched tool results.");
    }
    JSONArray request(int promptBudget, boolean thinking) throws JSONException {
        return request(promptBudget, thinking ? "high" : "off");
    }
    JSONArray request(int promptBudget, String defaultLevel) throws JSONException {
        String level = effort != null ? effort : enableThinking == null ? defaultLevel
                : enableThinking ? "high" : "off";
        if (listName != null && (client.required || ChatContext.tokens(clientTools.toString()) <= ToolDiscovery.resultBudget(promptBudget))) {
            while (tools.length() > 0) tools.remove(tools.length() - 1);
            for (int i = 0; i < clientTools.length(); i++) tools.put(clientTools.getJSONObject(i));
            listName = searchName = null;
        }
        JSONArray sent = client.prepare(messages, promptBudget, tools,
                !"off".equals(level));
        sent = ChatContext.withThinking(sent, !"off".equals(level));
        if ("low".equals(level) || "xhigh".equals(level))
            sent.getJSONObject(0).put("lab_reasoning_effort", level);
        return sent;
    }
    int policy(){
        if (client.required || effort != null) return CalloTurn.MAIN;
        if(!literal.isEmpty())return LiveAnswer.RESULT;
        // Route based on the client's turn count, independent of the built-in prompt.
        if (messages.length() != (addedCoderPrompt ? 2 : 1)) return CalloTurn.MAIN;
        int p=LiveAnswer.policy(prompt);
        if(tools.length()>0 && p!=LiveAnswer.LOCAL && p!=LiveAnswer.PATCH && p!=CalloTurn.CALLO)return CalloTurn.MAIN;
        return p;
    }
    /** Parses client functions first and private discovery functions second. */
    JSONObject parse(String text, boolean stream) {
        String answer = Thoughts.answerContent(text);
        JSONObject result = client.parseCalls(answer, stream);
        if (result == null && listName != null) result = discovery.parseCalls(answer, stream);
        return result;
    }

    JSONArray calls(String text, boolean stream) {
        JSONObject result = parse(text, stream);
        return result == null ? null : result.optJSONArray("tool_calls");
    }

    JSONObject response(String text, boolean stream, boolean length) throws JSONException {
        Thoughts.Frame frame = new Thoughts.Frame(text, true);
        String visible = frame.answer;
        JSONObject message = null;
        if (client.enabled()) {
            if (length) visible = client.truncatedContent(visible);
            else {
                message = client.parseCalls(visible, stream);
                if (message == null && (client.required || client.hasMarkup(visible)))
                    throw new IllegalArgumentException("Invalid tool call");
            }
        }
        return ConnectReply.message(frame, visible, message);
    }

    void appendCorrection() throws JSONException {
        // A retry depends on the current request and its tool results during compaction.
        messages.put(ChatContext.continuation(correction()));
    }

    String correction() throws JSONException {
        StringBuilder hint = new StringBuilder(client.parallel
                ? "Return one complete <tool_call> block per function. Functions and required arguments:"
                : "Return one complete function call. Functions and required arguments:");
        for (int i = 0; i < tools.length(); i++) {
            JSONObject fn = tools.getJSONObject(i).getJSONObject("function");
            JSONObject params = fn.optJSONObject("parameters");
            hint.append("\n").append(fn.getString("name")).append(" required ")
                    .append(params == null ? "[]" : params.optString("required", "[]"));
        }
        return hint.toString();
    }

    boolean internalDiscovery(JSONArray calls) throws Exception {
        if (calls == null) return false;
        for (int i = 0; i < calls.length(); i++) {
            if (lookup(calls.getJSONObject(i).getJSONObject("function").getString("name"))) return true;
        }
        return false;
    }

    String runDiscovery(String name, JSONObject args, int promptBudget) throws Exception {
        JSONArray rows = new JSONArray();
        Map<String, JSONObject> matches = new LinkedHashMap<>();
        for(int i=0;i<clientTools.length();i++){
            JSONObject fn=clientTools.getJSONObject(i).getJSONObject("function");
            String tool=fn.getString("name"), desc=fn.optString("description","");
            String server=serverName(tool);
            if(name.equals(listName)){
                String selected=args.optString("name","").trim();
                if(!selected.isEmpty()&&!ToolGlob.provider(selected, server, null))continue;
            }else{
                String nf=args.optString("name","").trim(), df=args.optString("description","").trim();
                int split = tool.indexOf("__");
                String bare = split > 0 ? tool.substring(split + 2) : tool;
                if (!nf.isEmpty() && !ToolGlob.tool(nf, tool, bare, server, null)) continue;
                if(!df.isEmpty()&&!ToolGlob.matches(df,desc))continue;
            }
            rows.put(ToolExamples.describe(new JSONObject().put("full_name", tool).put("description", desc),
                    schemas.get(tool), args.optBoolean("examples")));
            matches.put(tool, clientTools.getJSONObject(i));
        }
        String result = ToolDiscovery.forModel(ToolDiscovery.searchResult(rows, args, searchName), promptBudget, searchName);
        ToolDiscovery.activate(tools, result, ToolDiscovery.resultBudget(promptBudget), matches::get);
        return result;
    }

    private static String serverName(String tool){
        int namespaceEnd=tool.indexOf("__");
        if(namespaceEnd>0)return tool.substring(0,namespaceEnd);
        return "client";
    }
    private JSONObject discoverySchema(String name){
        try{
            JSONObject props=new JSONObject();
            if(name.equals(listName))props.put("name",new JSONObject().put("type","string"));
            else props.put("name",new JSONObject().put("type","string")).put("description",new JSONObject().put("type","string"));
            props.put("examples",new JSONObject().put("type","boolean").put("default",false));
            return new JSONObject().put("type","object").put("properties",props);
        }catch(Exception impossible){throw new AssertionError(impossible);}
    }
    private JSONObject discoveryTool(String name){
        try{return new JSONObject().put("type","function").put("function",new JSONObject().put("name",name)
            .put("description",name.equals(listName)?"List functions. Use {} for all or name for a provider.":"Find functions without running them. Use name for a full name, short name or provider, or description for a purpose like *weather*. Both filters must match if combined. Ignore case. * matches any text and ? one character.")
            .put("parameters",discoverySchema(name)));}
        catch(Exception impossible){throw new AssertionError(impossible);}
    }
}
