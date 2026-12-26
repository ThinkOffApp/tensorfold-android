package com.thinkoff.tensorfold;

import org.json.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class AgentRpcTest {
    static JSONObject request()throws Exception{
        return new JSONObject("{\"messages\":[{\"role\":\"user\",\"content\":\"Run tests and return only the failed count.\"}],"+
            "\"tools\":[{\"type\":\"function\",\"function\":{\"name\":\"test-1\",\"parameters\":{\"type\":\"object\",\"properties\":{\"limit\":{\"type\":\"integer\"}},\"required\":[\"limit\"]}}}]}");
    }
    static final String CALL="<tool_call>\n<function=test-1>\n<parameter=limit>\n3\n</parameter>\n</function>\n</tool_call>";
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
        assertTrue(rpc.internalDiscovery(rpc.calls(discover + discover,false)));
        assertTrue(rpc.internalDiscovery(rpc.calls(discover + CALL,false)));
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
    @Test public void rejectUnsafe()throws Exception{
        AgentRpc rpc=new AgentRpc(request());
        for(String bad:new String[]{"example "+CALL,CALL.replace("test-1","other"),CALL.replace("3","abc"),CALL.replace("</tool_call>","")})
            assertNull(rpc.calls(bad,false));
        assertNull(new AgentRpc(request().put("tool_choice","none")).calls(CALL,false));
    }
    @Test public void plain()throws Exception{
        JSONObject body=request();
        body.remove("tools");
        body.getJSONArray("messages").getJSONObject(0).put("content","Is 11 prime? Reply yes or no.");
        assertEquals(QuickAnswer.YESNO,new AgentRpc(body).policy());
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
}
