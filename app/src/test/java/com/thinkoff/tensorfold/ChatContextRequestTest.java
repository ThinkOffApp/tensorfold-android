package com.thinkoff.tensorfold;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public final class ChatContextRequestTest {
    @Test public void historySurvivesDisplayAndEffortChangesWithoutLeakingIntoAnswers() throws Exception {
        JSONObject first = ChatContext.assistant("<think>trace one</think>answer", true);
        JSONArray history = new JSONArray()
                .put(new JSONObject().put("role", "user").put("content", "first"))
                .put(first)
                .put(new JSONObject().put("role", "user").put("content", "second"));
        McpToolChain.appendResult(history, "list_tools", new JSONObject(), "trace two", "tools");
        history.put(ChatContext.assistant("done", true));
        JSONArray replay = ChatContext.withThinking(ChatContext.fit(new JSONArray(history.toString()), 48896), false);
        org.junit.Assert.assertEquals("answer", replay.getJSONObject(1).getString("content"));
        org.junit.Assert.assertEquals("trace one", replay.getJSONObject(1).getString("reasoning_content"));
        org.junit.Assert.assertEquals("trace two", replay.getJSONObject(3).getString("reasoning_content"));
        assertFalse(replay.getJSONObject(5).has("reasoning_content"));
    }

    @Test public void recoveryCanExplicitlyDisableThinkingWithoutChangingSavedMessages() throws Exception {
        JSONArray history = new JSONArray()
                .put(new JSONObject().put("role", "system").put("content", "Be concise."))
                .put(new JSONObject().put("role", "user").put("content", "Write a function."));

        JSONArray thinkingRequest = ChatContext.request(history, null, true);
        thinkingRequest.getJSONObject(0).put("lab_reasoning_effort", "high");
        JSONArray recoveryRequest = ChatContext.withThinking(thinkingRequest, false);

        assertTrue(thinkingRequest.getJSONObject(0).getBoolean("enable_thinking"));
        assertFalse(recoveryRequest.getJSONObject(0).getBoolean("enable_thinking"));
        assertFalse(recoveryRequest.getJSONObject(0).has("lab_reasoning_effort"));
        assertFalse(history.getJSONObject(0).has("enable_thinking"));
        assertFalse(thinkingRequest == recoveryRequest);
    }

    @Test public void defaultsAndRecoveryPreserveTheOriginalRequest() throws Exception {
        JSONArray history = new JSONArray().put(new JSONObject().put("role", "user").put("content", "Hi"));
        JSONArray tools = new JSONArray().put("example");
        for (String level : new String[]{"Off", "High", "On"}) {
            org.junit.Assert.assertEquals(ChatContext.request(history, tools, !level.equals("Off")).toString(),
                    ChatContext.request(history, tools, level).toString());
        }
        for (String level : new String[]{"Low", "XHigh"}) {
            JSONArray request = ChatContext.request(history, tools, level);
            JSONObject first = request.getJSONObject(0);
            assertTrue(first.getBoolean("enable_thinking"));
            org.junit.Assert.assertEquals(level.toLowerCase(java.util.Locale.ROOT), first.getString("lab_reasoning_effort"));
            assertFalse(ChatContext.withThinking(request, false).getJSONObject(0).has("lab_reasoning_effort"));
            assertFalse(history.getJSONObject(0).has("lab_reasoning_effort"));
        }
    }
    @org.junit.Test public void exactOverflowDropsWholeTurnsOnly() throws Exception {
        org.json.JSONArray h = new org.json.JSONArray("[{role:user,content:old},{role:assistant,content:called},"
                + "{role:tool,content:result},{role:user,content:latest}]");
        org.json.JSONArray next = ChatContext.trimOldest(ChatContext.withBudget(h,12032));
        org.junit.Assert.assertEquals(1, next.length());
        org.junit.Assert.assertEquals(12032, next.getJSONObject(0).getInt("lab_input_limit"));
        org.junit.Assert.assertNull(ChatContext.trimOldest(next));
        org.junit.Assert.assertFalse(h.getJSONObject(0).has("lab_input_limit"));
    }
}
