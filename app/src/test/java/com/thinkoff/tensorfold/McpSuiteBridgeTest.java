package com.thinkoff.tensorfold;

import org.junit.Assert;
import org.junit.Test;
import org.json.JSONObject;

public class McpSuiteBridgeTest {
    @Test public void listAndSearch_returnQualifiedToolFields() throws Exception {
        McpSettings.Selected s = McpSettingsTest.suite(McpConfig.BUILTIN_SPEC, "list_servers", "list_tools", "search_tools", "get_current_time");
        McpSettings.Binding adb = McpSettingsTest.suite(LocalMcpServers.ADB_URL, "list_devices").bindings.get(0);
        adb.serverName = "adbmcp"; adb.projectName = "yhuangsh/adbmcp"; adb.callName = "adbmcp__list_devices";
        s.bindings.add(adb);
        McpSettings.ProviderInfo local = provider("LocalFrontier", "localfrontier", true, 6);
        McpSettings.ProviderInfo adbProvider = provider("yhuangsh/adbmcp", "adbmcp", true, 37);
        McpSettings.ProviderInfo denied = provider("example/denied-tools", "denied", false, 4);
        s.providers.add(local); s.providers.add(adbProvider); s.providers.add(denied);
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
        Assert.assertEquals("yhuangsh/adbmcp", adbTool.getString("provider_name"));
        Assert.assertEquals("adbmcp__", adbTool.getString("namespace_prefix"));
        Assert.assertEquals(1, new JSONObject(McpSuiteBridge.listTools(new android.app.Application(),
                "{\"name\":\"yhuangsh/adbmcp\"}")).getJSONArray("tools").length());
        Assert.assertEquals(1, new JSONObject(McpSuiteBridge.listTools(new android.app.Application(),
                "{\"name\":\"adbmcp__\"}")).getJSONArray("tools").length());
        for (String providerPattern : new String[]{"adbmcp", "adbmcp__", "adbmcp__*", "adbmcp*"}) {
            Assert.assertEquals("list_tools provider alias: " + providerPattern, 1,
                    new JSONObject(McpSuiteBridge.listTools(new android.app.Application(),
                            new JSONObject().put("name", providerPattern).toString()))
                            .getJSONArray("tools").length());
            Assert.assertEquals("list_servers provider alias: " + providerPattern, 1,
                    new JSONObject(McpSuiteBridge.listServers(new android.app.Application(),
                            new JSONObject().put("name", providerPattern).toString()))
                            .getJSONArray("servers").length());
        }
        for (String toolPattern : new String[]{"list_devices", "*list_devices", "__list_devices", "*__list_devices"}) {
            JSONObject found = new JSONObject(McpSuiteBridge.searchTools(new android.app.Application(),
                    new JSONObject().put("name", toolPattern).toString()));
            Assert.assertTrue("search_tools name alias: " + toolPattern,
                    found.getJSONArray("tools").toString().contains("adbmcp__list_devices"));
        }
        for (String providerPattern : new String[]{"adbmcp", "adbmcp__"}) {
            JSONObject found = new JSONObject(McpSuiteBridge.searchTools(new android.app.Application(),
                    new JSONObject().put("name", providerPattern).toString()));
            Assert.assertEquals("search_tools provider alias: " + providerPattern, 1,
                    found.getJSONArray("tools").length());
            Assert.assertEquals("adbmcp__list_devices",
                    found.getJSONArray("tools").getJSONObject(0).getString("full_name"));
        }
        String searched = McpSuiteBridge.searchTools(new android.app.Application(),
            "{\"name\":\"*devices\",\"description\":\"d for list*\"}");
        Assert.assertTrue(searched.contains("adbmcp__list_devices"));
        Assert.assertFalse(searched.contains("localfrontier__get_current_time"));
        JSONObject servers = new JSONObject(McpSuiteBridge.listServers(new android.app.Application()));
        boolean hasAdb = false;
        for (int i = 0; i < servers.getJSONArray("servers").length(); i++)
            hasAdb |= "adbmcp__".equals(servers.getJSONArray("servers").getJSONObject(i).getString("namespace_prefix"));
        Assert.assertTrue(hasAdb);
        Assert.assertEquals(3, servers.getJSONArray("servers").length());
        Assert.assertEquals(4, servers.getJSONArray("servers").getJSONObject(2).getInt("tool_count"));
        Assert.assertFalse(servers.getJSONArray("servers").getJSONObject(2).getBoolean("enabled"));
        Assert.assertEquals(0, new JSONObject(McpSuiteBridge.listTools(new android.app.Application(),
                "{\"name\":\"example/denied-tools\"}")).getJSONArray("tools").length());
    }

    @Test public void bareNameIsNullWhenAnyProviderQueryFailed() throws Exception {
        McpSettings.Selected s = McpSettingsTest.suite(McpConfig.BUILTIN_SPEC, "echo");
        s.namesComplete = false;
        McpSettings.selected = s;
        JSONObject tool = new JSONObject(McpSuiteBridge.listTools(new android.app.Application(), "{}"))
                .getJSONArray("tools").getJSONObject(0);
        Assert.assertTrue(tool.isNull("bare_name"));
        Assert.assertEquals("localfrontier__echo", tool.getString("full_name"));
    }

    @Test public void unavailableCatalogIsDistinctFromNoMatches() throws Exception {
        McpSettings.Selected s = McpSettingsTest.suite(McpConfig.BUILTIN_SPEC, "echo");
        McpSettings.selected = s;
        try {
            String filter = "{\"name\":\"missing\"}";
            Assert.assertFalse(new JSONObject(McpSuiteBridge.searchTools(null, filter)).has("errors"));
            s.failed("missing__", "Provider unavailable");
            for (String value : new String[]{McpSuiteBridge.searchTools(null, filter),
                    McpSuiteBridge.listTools(null, filter), McpSuiteBridge.listServers(null),
                    ToolDiscovery.forModel(McpSuiteBridge.listTools(null, "{}"), 512)}) {
                JSONObject result = new JSONObject(value);
                Assert.assertTrue(result.getBoolean("incomplete"));
                Assert.assertEquals("Provider unavailable", result.getJSONObject("errors").getString("missing__"));
            }
        } finally {
            McpSettings.selected = null;
        }
    }

    private static McpSettings.ProviderInfo provider(String name, String namespace, boolean active, int count) {
        McpSettings.ProviderInfo p = new McpSettings.ProviderInfo();
        p.name = name; p.namespace = namespace; p.description = "test provider";
        p.active = active; p.toolCount = count;
        return p;
    }
}
