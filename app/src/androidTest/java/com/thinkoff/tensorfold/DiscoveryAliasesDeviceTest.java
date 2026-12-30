package com.thinkoff.tensorfold;

import static org.junit.Assert.*;

import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class DiscoveryAliasesDeviceTest {
    @Test public void builtInDiscoveryAliasesInvokeOnDevice() throws Exception {
        Context ctx = InstrumentationRegistry.getInstrumentation().getTargetContext();
        new McpSettings(ctx).refreshSuiteBlocking();
        McpSettings.Selected suite = McpSettings.selected;
        assertNotNull(suite);
        for (String name : new String[]{"list_tool_providers", "list_tools", "search_tools"}) {
            McpSettings.Binding binding = McpSettings.resolveBinding(suite, name);
            assertNotNull(name, binding);
            assertEquals("localfrontier__" + name, binding.callName);
            JSONObject result = new JSONObject(binding.link.invoke(binding.operation, "{}"));
            assertTrue(name, result.has(name.equals("list_tool_providers") ? "servers" : "tools") || result.has("names"));
        }
    }
}
