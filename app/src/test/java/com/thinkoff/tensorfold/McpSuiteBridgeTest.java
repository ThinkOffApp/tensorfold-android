package com.thinkoff.tensorfold;

import org.junit.Assert;
import org.junit.Test;
import org.json.JSONObject;

public class McpSuiteBridgeTest {
    @Test public void listAndSearch_returnQualifiedToolFields() throws Exception {
        McpSettings.Selected s = McpSettingsTest.suite(McpConfig.BUILTIN_SPEC, "list_servers", "list_tools", "search_tools", "get_current_time");
        McpSettings.Binding adb = McpSettingsTest.suite(LocalMcpServers.ADB_URL, "list_devices").bindings.get(0);
        adb.serverName = "adbmcp"; adb.callName = "adbmcp__list_devices";
        s.bindings.add(adb);
        McpSettings.selected = s;
        JSONObject list = new JSONObject(McpSuiteBridge.listTools(new android.app.Application(), "{}"));
        JSONObject adbTool = null;
        for (int i = 0; i < list.getJSONArray("tools").length(); i++) {
            JSONObject candidate = list.getJSONArray("tools").getJSONObject(i);
            if ("adbmcp__list_devices".equals(candidate.optString("full_name"))) adbTool = candidate;
        }
        Assert.assertNotNull(adbTool);
        Assert.assertEquals("adbmcp__list_devices", adbTool.getString("full_name"));
        Assert.assertNotNull(adbTool.getJSONObject("input_schema"));
        Assert.assertEquals("list_devices", adbTool.getString("bare_name"));
        String searched = McpSuiteBridge.searchTools(new android.app.Application(),
            "{\"name\":\"*devices\",\"description\":\"d for list*\"}");
        Assert.assertTrue(searched.contains("adbmcp__list_devices"));
        Assert.assertFalse(searched.contains("localfrontier__get_current_time"));
        JSONObject servers = new JSONObject(McpSuiteBridge.listServers(new android.app.Application()));
        boolean hasAdb = false;
        for (int i = 0; i < servers.getJSONArray("servers").length(); i++)
            hasAdb |= "adbmcp__".equals(servers.getJSONArray("servers").getJSONObject(i).getString("namespace_prefix"));
        Assert.assertTrue(hasAdb);
    }
}
