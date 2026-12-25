package com.thinkoff.tensorfold;

import org.json.JSONObject;
import org.junit.Assert;
import org.junit.Test;

public class McpConfigTest {
    @Test public void stdioBuiltinIsCanonical() {
        McpConfig.Entry e = McpConfig.parseSpec("python local_mcp.py", "");
        Assert.assertTrue(e.isStdio());
        Assert.assertEquals(McpConfig.BUILTIN_SPEC, e.spec());
        Assert.assertTrue(McpConfig.isInProcess(e.spec()));
    }

    @Test public void python3AndModuleArgs() throws Exception {
        JSONObject o = new JSONObject("{\"command\":\"python3\",\"args\":[\"-m\",\"local_mcp\"]}");
        Assert.assertEquals("python3 -m local_mcp", McpConfig.parseObject(o, "").spec());
    }

    @Test public void httpUrlUnchanged() {
        McpConfig.Entry e = McpConfig.parseSpec("http://127.0.0.1:8765/mcp", "tok");
        Assert.assertFalse(e.isStdio());
        Assert.assertEquals("http://127.0.0.1:8765/mcp", e.spec());
        Assert.assertEquals("tok", e.getToken());
        Assert.assertFalse(McpConfig.isInProcess(e.spec()));
    }

    @Test public void bootstrapMcpServersMap() {
        String json = "{\"mcpServers\":{\"python\":{\"command\":\"python\",\"args\":[\"local_mcp.py\"]},"
            + "\"zword\":{\"url\":\"http://127.0.0.1:8765/mcp\",\"headers\":{\"Authorization\":\"Bearer abc\"}}},"
            + "\"enableTool\":\"get_current_time\"}";
        java.util.List<McpConfig.Entry> entries = McpConfig.parseBootstrap(json);
        Assert.assertEquals(2, entries.size());
        Assert.assertTrue(entries.get(0).isStdio() || entries.get(1).isStdio());
        boolean sawHttp = false;
        for (McpConfig.Entry e : entries) {
            Assert.assertTrue(e.getName().matches("[a-z0-9]+"));
            if (!e.isStdio()) {
                sawHttp = true;
                Assert.assertEquals("abc", e.getToken());
            }
            Assert.assertEquals("get_current_time", e.getEnableTool());
        }
        Assert.assertTrue(sawHttp);
    }

    @Test public void serverNamesAreCanonicalAndRestricted() {
        Assert.assertEquals("mcpserver2", McpConfig.validatedName("McpServer2"));
        try { McpConfig.validatedName("my-server"); Assert.fail("special characters must be rejected"); }
        catch (IllegalArgumentException expected) { }
    }

    @Test public void legacyUrlAliasesStillOpenBuiltin() {
        Assert.assertEquals(McpConfig.BUILTIN_SPEC, McpConfig.parseSpec("local://python", "").spec());
        Assert.assertEquals(McpConfig.BUILTIN_SPEC, McpConfig.parseSpec("/python", "").spec());
        Assert.assertEquals(McpConfig.BUILTIN_SPEC, McpConfig.parseSpec("file:///python", "").spec());
    }

    @Test public void unknownStdioCommandRejected() {
        try {
            McpConfig.parseSpec("npx adbmcp", "");
            Assert.fail("expected rejection");
        } catch (IllegalArgumentException expected) {
            Assert.assertTrue(expected.getMessage().contains("python"));
        }
    }

    @Test public void newTermuxStdioIsSeparateBuiltin() {
        McpConfig.Entry e = McpConfig.parseSpec("python newtermux_mcp.py", "");
        Assert.assertEquals(McpConfig.NEWTERMUX_SPEC, e.spec());
        Assert.assertTrue(McpConfig.isInProcess(e.spec()));
        Assert.assertTrue(McpConfig.isNewTermux(e.spec()));
        Assert.assertEquals("newtermux_mcp", McpConfig.inProcessModule(e.spec()));
        Assert.assertEquals(McpConfig.NEWTERMUX_SPEC, McpConfig.parseSpec("/newtermux", "").spec());
        Assert.assertEquals("local_mcp", McpConfig.inProcessModule("python local_mcp.py"));
        Assert.assertFalse(McpConfig.isNewTermux("python local_mcp.py"));
    }
}
