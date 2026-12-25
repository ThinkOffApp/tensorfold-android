package com.thinkoff.tensorfold;

import org.json.JSONObject;
import org.junit.Assert;
import org.junit.Test;

public class McpSuiteBridgeTest {
    @Test public void listAndDescribe_useSelectedSuite() throws Exception {
        McpSettings.Selected s = McpSettingsTest.suite(McpConfig.BUILTIN_SPEC, "get_current_time");
        McpSettings.Binding adb = McpSettingsTest.suite(PhoneMcpServers.ADB_URL, "list_devices").bindings.get(0);
        adb.callName = "adb_list_devices";
        s.bindings.add(adb);
        McpSettings.selected = s;
        String list = McpSuiteBridge.listMcpTools(new android.app.Application(), "{}");
        JSONObject listed = new JSONObject(list);
        Assert.assertTrue(listed.getBoolean("ok"));
        Assert.assertEquals(2, listed.getInt("count"));
        String described = McpSuiteBridge.describeMcpTool(new android.app.Application(),
            new JSONObject().put("tool", "adb_list_devices").toString());
        JSONObject tool = new JSONObject(described);
        Assert.assertTrue(tool.getBoolean("ok"));
        Assert.assertEquals("adb_list_devices", tool.getString("name"));
        Assert.assertEquals("object", tool.getJSONObject("parameters").getString("type"));
    }
}