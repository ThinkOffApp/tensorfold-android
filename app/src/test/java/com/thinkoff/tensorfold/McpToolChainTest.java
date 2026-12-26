package com.thinkoff.tensorfold;

import java.util.Map;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Assert;
import org.junit.Test;

public class McpToolChainTest {
    private static final String RUN = "termux__run";
    private static final Map<String, String> TEST = Map.of("cmd", "python -m unittest");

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
        Assert.assertNotNull(McpToolChain.stopReason(history, RUN, TEST, McpToolChain.CODER_LIMIT));
        Map<String, String> edit = Map.of("cmd", "apply_patch < fix.diff");
        Assert.assertNotNull(McpToolChain.stopReason(history, RUN, edit, McpToolChain.CHAT_LIMIT));
        Assert.assertNull(McpToolChain.stopReason(history, RUN, edit, McpToolChain.CODER_LIMIT));
        McpToolChain.appendResult(history, RUN, edit, "", "patched");
        Assert.assertNull(McpToolChain.stopReason(history, RUN, TEST, McpToolChain.CODER_LIMIT));
        McpToolChain.appendResult(history, RUN, TEST, "", "passed");
        history.put(new JSONObject().put("role", "user").put("content", "Run it again."));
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
}
