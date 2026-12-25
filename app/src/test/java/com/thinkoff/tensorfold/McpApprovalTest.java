package com.thinkoff.tensorfold;

import org.junit.Assert;
import org.junit.Test;

public class McpApprovalTest {
    /** 500 ms is the Chromium / WICG permission-prompt cooldown; see McpApproval.MIN_VISIBLE_MS. */
    @Test public void tapBeforeMinVisibleIsProbablyAccidental() {
        Assert.assertTrue(McpApproval.probablyAccidental(1_000, 1_000 + McpApproval.MIN_VISIBLE_MS - 1));
        Assert.assertFalse(McpApproval.probablyAccidental(1_000, 1_000 + McpApproval.MIN_VISIBLE_MS));
        Assert.assertFalse(McpApproval.probablyAccidental(1_000, 1_600));
    }

    @Test public void promptCopyIsSharedByCardAndNotification() {
        McpApproval.Prompt p = new McpApproval.Prompt("python local_mcp.py", "get_current_time", "{\"timezone\":\"UTC\"}");
        Assert.assertEquals("python local_mcp.py", p.server);
        Assert.assertEquals("get_current_time", p.tool);
        Assert.assertEquals("Allow get_current_time?", p.title());
        Assert.assertEquals("python local_mcp.py", p.shownServer);
        Assert.assertEquals("get_current_time", p.shownTool);
        Assert.assertTrue(p.shownArgs.contains("\"timezone\""));
        Assert.assertTrue(p.body().startsWith("python local_mcp.py\nget_current_time\n\n"));
        Assert.assertEquals(McpApproval.LABEL_ONCE, McpApproval.label(McpApproval.CHOICE_ONCE));
        Assert.assertEquals(McpApproval.LABEL_ALWAYS, McpApproval.label(McpApproval.CHOICE_ALWAYS));
        Assert.assertEquals(McpApproval.LABEL_DENY, McpApproval.label(McpApproval.CHOICE_DENY));
    }

    @Test public void displayKeepsRawIdentityForGrants() {
        McpApproval.Prompt p = new McpApproval.Prompt("file:///python", "get_current_time", "{}");
        Assert.assertEquals("file:///python", p.server);
        Assert.assertEquals("python local_mcp.py", p.shownServer);
    }

    @Test public void toolNameDropsBidiNewlinesAndControls() {
        McpApproval.Clean c = McpApproval.shownTool("get\ncurrent\u202E_time\u0007");
        Assert.assertEquals("get current_time", c.text);
        Assert.assertTrue(c.changed);
        Assert.assertEquals("Allow get current_time?", McpApproval.title("get\ncurrent\u202E_time\u0007"));
    }

    @Test public void emptyOrInvisibleToolGetsFallback() {
        Assert.assertEquals("(unnamed tool)", McpApproval.shownTool("\u200B\u202E").text);
        Assert.assertEquals("(unnamed tool)", McpApproval.shownTool("").text);
        Assert.assertEquals("(unnamed tool)", McpApproval.shownTool(null).text);
    }

    @Test public void longToolNameIsCapped() {
        StringBuilder raw = new StringBuilder();
        for (int i = 0; i < McpApproval.MAX_TOOL + 20; i++) raw.append('a');
        McpApproval.Clean c = McpApproval.shownTool(raw.toString());
        Assert.assertTrue(c.changed);
        Assert.assertTrue(c.text.endsWith("\u2026"));
        Assert.assertEquals(McpApproval.MAX_TOOL + 1, c.text.codePointCount(0, c.text.length()));
    }

    @Test public void argsDropBidiAndCapCombiningMarks() {
        McpApproval.Clean c = McpApproval.shownArgs("{\"q\":\"safe\u202Eevil\",\"z\":\"a\u0301\u0301\u0301\u0301\"}");
        Assert.assertFalse(c.text.contains("\u202E"));
        Assert.assertFalse(c.text.contains("\u0301\u0301\u0301"));
        Assert.assertTrue(c.changed);
        McpApproval.Prompt p = new McpApproval.Prompt("python local_mcp.py", "echo\u202E", "{\"q\":\"ok\"}");
        Assert.assertEquals("echo\u202E", p.tool);
        Assert.assertEquals("echo", p.shownTool);
        Assert.assertTrue(p.body().contains(p.shownArgs));
        Assert.assertTrue(p.displayChanged);
        Assert.assertTrue(p.body().contains("Some characters were hidden"));
        Assert.assertFalse(p.body().contains("\u202E"));
    }

    @Test public void hugeArgsAreShortened() {
        StringBuilder raw = new StringBuilder("{\"x\":\"");
        for (int i = 0; i < McpApproval.MAX_ARGS + 50; i++) raw.append('n');
        raw.append("\"}");
        McpApproval.Clean c = McpApproval.shownArgs(raw.toString());
        Assert.assertTrue(c.changed);
        Assert.assertTrue(c.text.endsWith("\u2026"));
        Assert.assertTrue(c.text.codePointCount(0, c.text.length()) <= McpApproval.MAX_ARGS + 1);
    }
}
