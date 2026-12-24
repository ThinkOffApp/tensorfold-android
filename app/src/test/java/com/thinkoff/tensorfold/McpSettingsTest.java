package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.junit.Assert;
import org.junit.Test;

/** Host tests for local:// MCP wiring added on the fork. */
public class McpSettingsTest {
    static final class StubLink implements McpLink {
        final String url;
        StubLink(String url) { this.url = url; }
        @Override public String getUrl() { return url; }
        @Override public java.util.List<Remote.Operation> list() {
            return java.util.List.of(new Remote.Operation("get_current_time", "UTC time", "{\"type\":\"object\"}"));
        }
        @Override public String invoke(Remote.Operation op, String args) { return "UTC 2026-01-01T00:00:00+00:00"; }
    }

    static McpSettings.Selected localSelected() {
        McpSettings.Selected s = new McpSettings.Selected();
        s.link = new StubLink("local://python");
        s.operation = s.link.list().get(0);
        return s;
    }

    static McpSettings.Selected httpSelected() {
        McpSettings.Selected s = new McpSettings.Selected();
        s.link = new StubLink("http://127.0.0.1:8765/mcp");
        s.operation = s.link.list().get(0);
        return s;
    }

    @Test public void localLink() {
        Assert.assertTrue(McpSettings.localLink(localSelected()));
        Assert.assertFalse(McpSettings.localLink(httpSelected()));
    }

    @Test public void matchesToolCall_localUsesMcpRemote() {
        McpSettings.Selected s = localSelected();
        Assert.assertTrue(McpSettings.matchesToolCall(s, "mcp_remote"));
        Assert.assertFalse(McpSettings.matchesToolCall(s, "get_current_time"));
    }

    @Test public void matchesToolCall_httpUsesRealNames() throws Exception {
        McpSettings.Selected s = httpSelected();
        Assert.assertFalse(McpSettings.matchesToolCall(s, "mcp_remote"));
        Assert.assertTrue(McpSettings.matchesToolCall(s, "get_current_time"));
    }

    @Test public void labTools_localWrapsMcpRemote() throws Exception {
        JSONArray tools = McpSettings.labTools(localSelected());
        Assert.assertEquals(1, tools.length());
        Assert.assertEquals("mcp_remote", tools.getJSONObject(0).getJSONObject("function").getString("name"));
    }

    @Test public void promptSingleTool_mentionsMcpRemote() {
        String p = McpSettings.promptSingleTool(localSelected());
        Assert.assertTrue(p.contains("mcp_remote"));
        Assert.assertTrue(p.contains("get_current_time"));
    }
}