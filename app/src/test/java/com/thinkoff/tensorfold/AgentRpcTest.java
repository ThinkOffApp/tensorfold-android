package com.thinkoff.tensorfold;

import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class AgentRpcTest {
    @Test public void coderPromptFollowsEffectiveToolsAndDoesNotMutateHistory() throws Exception {
        for (String mode : new String[]{"missing", "empty", "none", "auto", "required"}) {
            JSONObject body = request();
            if (mode.equals("missing")) body.remove("tools");
            else if (mode.equals("empty")) body.put("tools", new JSONArray());
            else body.put("tool_choice", mode);
            boolean enabled = mode.equals("auto") || mode.equals("required");
            AgentRpc rpc = new AgentRpc(body, true);
            for (boolean thinking : new boolean[]{true, false}) {
                JSONArray sent = rpc.request(8192, thinking);
                assertEquals(2, sent.length());
                JSONObject first = sent.getJSONObject(0);
                assertEquals("system", first.getString("role"));
                assertEquals(enabled, first.has("lab_tools"));
                assertEquals(enabled, first.getString("content").contains("tools"));
                assertTrue(first.getString("content").startsWith(SystemText.coderInstruction("Qwen4", enabled)));
            }
            assertEquals(1, body.getJSONArray("messages").length());
        }
    }

    @Test public void clientOwnsSystemTextAndMayOptOutOfDefaults() throws Exception {
        for (String role : new String[]{"system", "developer"}) {
            for (String text : new String[]{"", "Only JSON"}) {
                JSONObject body = request();
                body.put("messages", new JSONArray().put(new JSONObject().put("role", role).put("content", text))
                        .put(body.getJSONArray("messages").get(0)));
                JSONArray sent = new AgentRpc(body, true).request(8192, true);
                assertEquals(2, sent.length());
                assertEquals(text, sent.getJSONObject(0).getString("content"));
                assertTrue(sent.getJSONObject(0).has("lab_tools"));
            }
        }
        assertEquals(1, new AgentRpc(request(), false).messages.length());
        assertEquals(1, new AgentRpc(request().put("use_default_system_prompt", false), true).messages.length());
        assertThrows(IllegalArgumentException.class, () ->
                new AgentRpc(request().put("use_default_system_prompt", "false"), true));
    }

    static JSONObject request()throws Exception{
        return new JSONObject("{\"messages\":[{\"role\":\"user\",\"content\":\"Run tests and return only the failed count.\"}],"+
            "\"tools\":[{\"type\":\"function\",\"function\":{\"name\":\"test-1\",\"parameters\":{\"type\":\"object\",\"properties\":{\"limit\":{\"type\":\"integer\"}},\"required\":[\"limit\"]}}}]}");
    }
    static final String CALL="<tool_call>\n<function=test-1>\n<parameter=limit>\n3\n</parameter>\n</function>\n</tool_call>";
    @Test public void correctionCannotReplaceTheCurrentRequest() throws Exception {
        AgentRpc rpc = new AgentRpc(request());
        rpc.appendCorrection();
        JSONArray sent = rpc.request(4096, false);
        assertEquals(2, sent.length());
        assertNull(ChatContext.trimOldest(sent));
    }

    @Test public void groupsValidateBeforeReturningAndMatchReversedResults() throws Exception {
        JSONObject body = request();
        AgentRpc rpc = new AgentRpc(body);
        String pair = CALL + "\n" + CALL.replace("3","7");
        JSONObject streamed = rpc.response("<think>plan</think>Checking.\n" + pair, true, false);
        assertEquals("Checking.", streamed.getString("content"));
        assertEquals("plan", streamed.getString("reasoning_content"));
        JSONArray deltas = streamed.getJSONArray("tool_calls");
        assertEquals(2, deltas.length());
        for (int i=0;i<2;i++) assertEquals(i,deltas.getJSONObject(i).getInt("index"));
        for (String bad : new String[]{CALL + " prose " + CALL, pair + " extra", CALL + "<function=x>",
                CALL + CALL.replace("3","bad"), CALL + CALL.replace("test-1","other")})
            assertNull(rpc.calls(bad,false));
        assertNull(new AgentRpc(request().put("parallel_tool_calls",false)).calls(pair,false));
        assertThrows(IllegalArgumentException.class, () -> new AgentRpc(request().put("parallel_tool_calls","false")));
        JSONObject named = request();
        assertNull(new AgentRpc(named.put("tool_choice",named.getJSONArray("tools").get(0))).calls(pair,false));
        JSONObject answer = rpc.response(pair,false,false);
        JSONArray calls = answer.getJSONArray("tool_calls");
        assertFalse(calls.getJSONObject(1).has("index"));
        assertNotEquals(calls.getJSONObject(0).getString("id"), calls.getJSONObject(1).getString("id"));
        JSONArray history = body.getJSONArray("messages").put(answer);
        for (int i=1;i>=0;i--) {
            history.put(new JSONObject().put("role","tool").put("content","result"+i)
                    .put("tool_call_id",calls.getJSONObject(i).getString("id")));
            if (i == 1) assertThrows(IllegalArgumentException.class, () -> new AgentRpc(new JSONObject(body.toString())));
        }
        AgentRpc follow = new AgentRpc(body);
        assertEquals("result0", follow.messages.getJSONObject(2).getString("content"));
        assertEquals("result1", follow.messages.getJSONObject(3).getString("content"));
    }

    @Test public void toolRoundTrip()throws Exception{
        JSONObject body=request();
        AgentRpc rpc=new AgentRpc(body);
        assertEquals(CalloTurn.MAIN,rpc.policy());
        assertTrue(rpc.request(49152,true).getJSONObject(0).has("lab_tools"));
        assertFalse(rpc.messages.getJSONObject(0).has("lab_tools"));
        assertEquals(1,rpc.tools.length());
        assertEquals(1,rpc.clientTools.length());
        assertEquals(0,rpc.calls(CALL,true).getJSONObject(0).getInt("index"));
        JSONArray calls=rpc.calls(CALL,false);
        assertFalse(calls.getJSONObject(0).has("index"));
        assertEquals("{\"limit\":3}",calls.getJSONObject(0).getJSONObject("function").getString("arguments"));
        body.getJSONArray("messages").put(new JSONObject().put("role","assistant").put("tool_calls",calls).put("content",JSONObject.NULL))
            .put(new JSONObject().put("role","tool").put("tool_call_id",calls.getJSONObject(0).getString("id")).put("content","tests=8 failed=2"));
        AgentRpc follow=new AgentRpc(body);
        assertEquals("2",follow.literal);
        assertEquals(LiveAnswer.RESULT,follow.policy());
        assertEquals(3,follow.messages.getJSONObject(1).getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function").getJSONObject("arguments").getInt("limit"));
        body.getJSONArray("messages").getJSONObject(2).put("tool_call_id","wrong");
        try{new AgentRpc(body);fail();}catch(IllegalArgumentException expected){}
    }
    @Test public void discoveryIsInternalAndRealCallKeepsClientName()throws Exception{
        AgentRpc rpc=new AgentRpc(request());
        String discover="<tool_call><function=list_tools></function></tool_call>";
        JSONArray internal=rpc.calls(discover,false);
        assertTrue(rpc.internalDiscovery(internal));
        assertEquals(2, rpc.calls(discover + discover,false).length());
        assertNull(rpc.calls(discover + CALL,false));
        assertTrue(rpc.runDiscovery("list_tools",new JSONObject(),49152).contains("test-1"));
        assertEquals(3,rpc.tools.length());
        assertEquals("test-1",rpc.tools.getJSONObject(2).getJSONObject("function").getString("name"));
        rpc.runDiscovery("list_tools",new JSONObject(),49152);
        assertEquals(3,rpc.tools.length());
        JSONArray actual=rpc.calls(CALL,false);
        assertFalse(rpc.internalDiscovery(actual));
        assertEquals("test-1",actual.getJSONObject(0).getJSONObject("function").getString("name"));
    }
    @Test public void reasoningBeforeToolCallDoesNotHideCall()throws Exception{
        AgentRpc rpc=new AgentRpc(request());
        JSONArray calls=rpc.calls("<think>Inspecting the request and choosing the test tool.</think>"+CALL,false);
        assertNotNull(calls);
        assertEquals("test-1",calls.getJSONObject(0).getJSONObject("function").getString("name"));
    }
    @Test public void singleCallVariantsReachTheClientWithoutRescuingBrokenBatches() throws Exception {
        AgentRpc rpc = new AgentRpc(request());
        String python = "<tool_call>\ntest-1(limit=3)</tool_call>";
        String dropped = "<tool_call>\ntest-1>\n<parameter=limit>3</parameter></tool_call>";
        String wrapped = "{\"function_call\":{\"name\":\"test-1\",\"arguments\":{\"limit\":3}}}";
        for (String reply : new String[]{python, dropped, wrapped}) {
            for (boolean stream : new boolean[]{false, true}) {
                JSONObject message = rpc.response(reply, stream, false);
                JSONArray calls = message.getJSONArray("tool_calls");
                assertEquals(1, calls.length());
                JSONObject call = calls.getJSONObject(0);
                assertEquals(stream, call.has("index"));
                JSONObject fn = call.getJSONObject("function");
                assertEquals("test-1", fn.getString("name"));
                assertEquals(3, new JSONObject(fn.getString("arguments")).getInt("limit"));
            }
            assertNull(rpc.calls(CALL + reply, false));
            assertNull(rpc.calls(reply + CALL, false));
            assertNull(rpc.calls(reply + python, false));
        }
    }

    @Test public void rejectUnsafe()throws Exception{
        AgentRpc rpc=new AgentRpc(request());
        for(String bad:new String[]{"Example: `"+CALL+"`",CALL.replace("test-1","other"),CALL.replace("3","abc"),CALL.replace("</function>","")})
            assertNull(rpc.calls(bad,false));
        assertNull(new AgentRpc(request().put("tool_choice","none")).calls(CALL,false));
    }
    @Test public void requiredCallsAreNativeAndBounded() throws Exception {
        AgentRpc rpc = new AgentRpc(request().put("tool_choice", "required"));
        JSONArray sent = rpc.request(4096, true);
        assertTrue(sent.getJSONObject(0).getString("content").startsWith("Call one or more functions."));
        assertEquals(1, sent.getJSONObject(0).getJSONArray("lab_tools").length());
        assertEquals(1, rpc.messages.length());
        assertEquals(CalloTurn.MAIN, rpc.policy());
        assertThrows(IllegalArgumentException.class, () -> rpc.response("no", false, false));
        assertThrows(IllegalArgumentException.class, () -> rpc.request(130, false));
        for (boolean stream : new boolean[]{true, false}) {
            String text = "<think>plan</think>Checking.\n" + CALL.replace("</tool_call>", "");
            JSONObject result = rpc.response(text, stream, false);
            assertEquals("Checking.", result.getString("content"));
            assertEquals("plan", result.getString("reasoning_content"));
            assertEquals(stream, result.getJSONArray("tool_calls").getJSONObject(0).has("index"));
            JSONObject limited = rpc.response(text, stream, true);
            assertFalse(limited.has("tool_calls"));
            assertEquals("Checking.", limited.getString("content"));
        }
    }

    @Test public void forcedToolRejectsOtherNamesAndExamplesStayText() throws Exception {
        JSONObject body = request();
        JSONObject selected = body.getJSONArray("tools").getJSONObject(0);
        body.getJSONArray("tools").put(new JSONObject(selected.toString().replace("test-1", "other")));
        AgentRpc rpc = new AgentRpc(body.put("tool_choice", selected));
        assertEquals(1, rpc.clientTools.length());
        assertNull(rpc.calls(CALL.replace("test-1","other"), false));
        AgentRpc auto = new AgentRpc(request());
        String example = "~~~\n" + CALL + "\n~~~";
        assertEquals(example, auto.response(example, false, false).getString("content"));
        assertNull(auto.calls("<think>" + CALL + "</think>", false));
    }

    @Test public void discoveryGlobAliases() throws Exception {
        AgentRpc rpc = new AgentRpc(new JSONObject(request().toString().replace("test-1", "zword__foo")));
        for (String pattern : new String[]{"ZWORD","zword__","zword__*","zword*","foo","*foo","__foo","*__foo","F?O"}) {
            JSONObject args = new JSONObject().put("name", pattern);
            assertTrue(pattern, rpc.runDiscovery("search_tools",args,49152).contains("zword__foo"));
            if (pattern.startsWith("z")) assertTrue(rpc.runDiscovery("list_tools",args,49152).contains("zword__foo"));
        }
        assertFalse(ToolGlob.matches("f.o","foo"));
        assertTrue(ToolGlob.matches("*BAR","foo\nbar"));
        assertFalse(ToolGlob.matches("foo","foobar"));
    }

    @Test public void plain()throws Exception{
        JSONObject body=request();
        body.remove("tools");
        body.getJSONArray("messages").getJSONObject(0).put("content","Is 11 prime? Reply yes or no.");
        assertEquals(QuickAnswer.YESNO,new AgentRpc(body).policy());
        assertEquals(QuickAnswer.YESNO,new AgentRpc(body, true).policy());
        body.getJSONArray("messages").put(new JSONObject().put("role","user").put("content","What is 4?"));
        assertEquals(CalloTurn.MAIN,new AgentRpc(body).policy());
    }
    @Test public void clientOwnsDiscoveryNames() throws Exception {
        for (String name : new String[]{"list_tools", "search_tools"}) {
            AgentRpc rpc = new AgentRpc(new JSONObject(request().toString().replace("test-1", name)));
            String call = "<tool_call><function=" + name + "><parameter=limit>3</parameter></function></tool_call>";
            assertFalse(rpc.internalDiscovery(rpc.calls(call, false)));
            rpc.request(49152, true);
            assertEquals(name, rpc.tools.getJSONObject(0).getJSONObject("function").getString("name"));
            assertNotNull(rpc.calls(call, true));
        }
    }
    @Test public void retry()throws Exception{
        for(String mode:new String[]{"agree","disagree","weak","invalid","rejected"}){
            CalloTurn t=CalloTurnTest.fixture(new String[0],"A");
            t.adaptive=true;
            t.scorer=(q,a,c)->{
                boolean second=t.budget==8;
                int i=second && mode.equals("disagree")?0:1;
                double p=second?.62:mode.equals("rejected")?.6:.79;
                return new JSONObject().put("choice",i==1?"B":"A").put("passes",1)
                    .put("mass",second && mode.equals("weak")?.3:.99).put("top",second && mode.equals("invalid")?34:32+i)
                    .put("probs",new JSONArray(new double[]{i==0?p:1-p,i==1?p:1-p,0})).toString();
            };
            assertEquals(mode,mode.equals("agree")?1:-1,t.select("state","pick",new String[]{"x","y","z"}));
        }
    }
    @Test public void profileSelectionIsScopedToOneRequest() {
        assertTrue(ConnectServer.selectCoder("qwen4-coder", true));
        assertFalse(ConnectServer.selectCoder("qwen4-chat", true));
        assertTrue(ConnectServer.selectCoder("qwen4-listed", true));
        assertFalse(ConnectServer.selectCoder("qwen4-35b-a3b", false));
        assertThrows(IllegalArgumentException.class, () -> ConnectServer.selectCoder("qwen4-coder", false));
        assertThrows(IllegalArgumentException.class, () -> ConnectServer.selectCoder("unknown", true));
    }

    @Test public void omittedEffortUsesSelectedLevel() throws Exception {
        for (String level : AgentRpc.EFFORTS) {
            JSONObject first = new AgentRpc(request()).request(12032, level).getJSONObject(0);
            assertEquals(!level.equals("off"), first.optBoolean("enable_thinking"));
            assertEquals(level.equals("low") || level.equals("xhigh") ? level : "",
                    first.optString("lab_reasoning_effort"));
        }
    }
    @Test public void explicitEffortOverridesBothDefaults() throws Exception {
        for (String level : new String[]{"off","low","high","xhigh"}) {
            AgentRpc rpc = new AgentRpc(request().put("reasoning_effort", level));
            JSONObject first = rpc.request(12032, "off".equals(level)).getJSONObject(0);
            assertEquals(!"off".equals(level), first.optBoolean("enable_thinking"));
            assertEquals("low".equals(level) || "xhigh".equals(level) ? level : "",
                    first.optString("lab_reasoning_effort"));
            assertFalse(rpc.messages.getJSONObject(0).has("lab_reasoning_effort"));
        }
        try { new AgentRpc(request().put("reasoning_effort", "bogus")); fail(); }
        catch (IllegalArgumentException expected) {}
    }
    @Test public void generatedAndRepeatedThoughtsNeverBecomeCalls() throws Exception {
        AgentRpc rpc = new AgentRpc(request());
        for (String prefix : new String[]{"", " ", "answer", "<think>first</think>", "<think>"}) {
            assertNull(rpc.calls(prefix + "<think>" + CALL, false));
            assertNull(rpc.calls(prefix + "<think>" + CALL + "</think>", false));
        }
        assertNotNull(rpc.calls("<think>" + CALL + "</think>" + CALL, false));
    }
}
