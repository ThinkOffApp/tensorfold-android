package com.thinkoff.tensorfold;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

public final class ChatContextRequestTest {
    @Test public void recoveryCanExplicitlyDisableThinkingWithoutChangingSavedMessages() throws Exception {
        JSONArray history = new JSONArray()
                .put(new JSONObject().put("role", "system").put("content", "Be concise."))
                .put(new JSONObject().put("role", "user").put("content", "Write a function."));

        JSONArray thinkingRequest = ChatContext.request(history, null, true);
        JSONArray recoveryRequest = ChatContext.withThinking(thinkingRequest, false);

        assertTrue(thinkingRequest.getJSONObject(0).getBoolean("enable_thinking"));
        assertFalse(recoveryRequest.getJSONObject(0).getBoolean("enable_thinking"));
        assertFalse(history.getJSONObject(0).has("enable_thinking"));
        assertFalse(thinkingRequest == recoveryRequest);
    }
}
