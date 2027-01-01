package com.thinkoff.tensorfold;

import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Assert;
import org.junit.Test;

public class McpToolChainTest {
    private static final String RUN = "termux__run";
    private static final Map<String, String> TEST = Map.of("cmd", "python -m unittest");

    @Test public void groupedResultsRestoreInPlaceAndKeepOneThought() throws Exception {
        JSONArray history = new JSONArray(), bubbles = new JSONArray();
        JSONObject group = null;
        for (int i = 1; i <= 2; i++) {
            group = McpToolChain.appendResult(history, group, RUN, new JSONObject().put("n", i),
                    "checking", "plan", "output" + i);
            JSONObject bubble = new JSONObject().put("role", "assistant").put("position", i).put("total", 2);
            ChatDetails.link(bubble, group);
            bubbles.put(bubble);
            Assert.assertEquals(i + 1, history.length());
            Assert.assertEquals(i, group.getJSONArray("tool_calls").length());
            Assert.assertEquals(bubble.getString("message_id"), history.getJSONObject(i).getString("tool_call_id"));
            Assert.assertEquals(i, ChatDetails.restore(history, bubbles).size());
        }
        Map<Integer, ChatDetails> restored = ChatDetails.restore(new JSONArray(history.toString()), bubbles);
        Assert.assertEquals("plan", restored.get(0).thought);
        Assert.assertEquals("", restored.get(1).thought);
        Assert.assertEquals("2/2 · run", restored.get(1).label());
        Assert.assertEquals("output2", restored.get(1).result);
        Assert.assertNotNull(McpToolChain.stopReason(history, "different", TEST, 2));
        history.getJSONObject(2).put("tool_call_id","different");
        Assert.assertNull(McpToolChain.sourceCall(history, 2));
        Assert.assertNull(ChatDetails.restore(history, bubbles).get(1));
    }

    @Test public void discoveryEditTestAndFollowUp() throws Exception {
        JSONArray history = new JSONArray();
        McpToolChain.appendResult(history, "localfrontier__search_tools", Map.of("name", RUN), "", "schema");
        Assert.assertNull(McpToolChain.stopReason(history, RUN, TEST, McpToolChain.CHAT_LIMIT));
        McpToolChain.appendResult(history, RUN, TEST, "separate", "1 failure");
        JSONObject assistant = history.getJSONObject(2);
        Assert.assertEquals("assistant", assistant.getString("role"));
        Assert.assertEquals("", assistant.getString("content"));
        Assert.assertEquals("separate", assistant.getString("reasoning_content"));
        Assert.assertEquals(RUN, assistant.getJSONArray("tool_calls").getJSONObject(0)
                .getJSONObject("function").getString("name"));
        Assert.assertEquals("tool", history.getJSONObject(3).getString("role"));
        Assert.assertEquals("1 failure", history.getJSONObject(3).getString("content"));
        Assert.assertNull(McpToolChain.stopReason(history, RUN, TEST, McpToolChain.CODER_LIMIT));
        Map<String, String> edit = Map.of("cmd", "apply_patch < fix.diff");
        Assert.assertNotNull(McpToolChain.stopReason(history, RUN, edit, 2));
        Assert.assertNull(McpToolChain.stopReason(history, RUN, edit, McpToolChain.CHAT_LIMIT));
        Assert.assertNull(McpToolChain.stopReason(history, RUN, edit, McpToolChain.CODER_LIMIT));
        McpToolChain.appendResult(history, RUN, edit, "", "patched");
        Assert.assertNull(McpToolChain.stopReason(history, RUN, TEST, McpToolChain.CODER_LIMIT));
        McpToolChain.appendResult(history, RUN, TEST, "", "passed");
        history.put(new JSONObject().put("role", "user").put("content", "Run it again."));
        Assert.assertNull(McpToolChain.stopReason(history, RUN, TEST, McpToolChain.CHAT_LIMIT));
    }

    @Test public void identicalCallIsNotBlocked() throws Exception {
        JSONArray history = new JSONArray();
        McpToolChain.appendResult(history, RUN, TEST, "", "first");
        Assert.assertNull(McpToolChain.stopReason(history, RUN, TEST, McpToolChain.CHAT_LIMIT));
        McpToolChain.appendResult(history, RUN, TEST, "", "second");
        Assert.assertNull(McpToolChain.stopReason(history, RUN, TEST, McpToolChain.CHAT_LIMIT));
    }

    @Test public void coderLimitBoundsAlternatingCalls() throws Exception {
        JSONArray history = new JSONArray();
        for (int i = 0; i < McpToolChain.CODER_LIMIT; i++) {
            Map<String, String> args = Map.of("cmd", "echo " + (i % 2));
            Assert.assertNull(McpToolChain.stopReason(history, RUN, args, McpToolChain.CODER_LIMIT));
            McpToolChain.appendResult(history, RUN, args, "", "ok");
        }
        Assert.assertNotNull(McpToolChain.stopReason(history, RUN, TEST, McpToolChain.CODER_LIMIT));
    }
    @org.junit.Test public void localExecutionRequiresCompleteTypedFrames() throws Exception {
        String schema = "{properties:{x2:{type:boolean},body:{type:string},ids:{type:array}},required:[x2]}";
        String call = "<tool_call><function=termux__fixture><parameter=x2>false</parameter>"
                + "<parameter=body>\n    indent  \n</parameter><parameter=ids>[1,2]</parameter></function></tool_call>";
        for (int i = 0; i < call.length(); i++)
            Assert.assertNull(ConnectTools.localArguments(call.substring(0,i), "termux__fixture", schema));
        org.json.JSONObject args = ConnectTools.localArguments(call, "termux__fixture", schema);
        Assert.assertEquals(Boolean.FALSE, args.get("x2"));
        Assert.assertEquals("    indent  ", args.getString("body"));
        Assert.assertEquals(2, args.getJSONArray("ids").length());
        Assert.assertNull(ConnectTools.localArguments("<think>"+call+"</think>", "termux__fixture", schema));
        Assert.assertNull(ConnectTools.localArguments(call.replace("false","bad"), "termux__fixture", schema));
    }
    @org.junit.Test public void preservesProseBesideToolAndReasoning() throws Exception {
        JSONArray h = new JSONArray();
        org.json.JSONObject assistant = McpToolChain.appendResult(h, RUN, new org.json.JSONObject(),
                "The answer is 42.", "plan", "ok");
        Assert.assertEquals("The answer is 42.", assistant.getString("content"));
        Assert.assertEquals("plan", assistant.getString("reasoning_content"));
        Assert.assertEquals("ok", h.getJSONObject(1).getString("content"));
    }
    @Test public void recoveryDoesNotResetQuotaOrBecomeAnIndependentTurn() throws Exception {
        JSONArray h = new JSONArray().put(new JSONObject().put("role", "user").put("content","fix"));
        McpToolChain.appendResult(h, RUN, TEST, "", "ok");
        h.put(ChatContext.continuation("retry"));
        Assert.assertNotNull(McpToolChain.stopReason(h, "other", TEST, 1));
        Assert.assertNull(McpToolChain.stopReason(h, RUN, TEST, 12));
        Assert.assertNull(ChatContext.trimOldest(h));
    }
}
