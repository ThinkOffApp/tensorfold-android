package com.thinkoff.tensorfold;

import org.junit.Assert;
import org.junit.Test;

public class ToolApprovalTest {
    /** 500 ms is the Chromium / WICG permission-prompt cooldown; see ToolApproval.MIN_VISIBLE_MS. */
    @Test public void tapBeforeMinVisibleIsProbablyAccidental() {
        Assert.assertTrue(ToolApproval.probablyAccidental(1_000, 1_000 + ToolApproval.MIN_VISIBLE_MS - 1));
        Assert.assertFalse(ToolApproval.probablyAccidental(1_000, 1_000 + ToolApproval.MIN_VISIBLE_MS));
        Assert.assertFalse(ToolApproval.probablyAccidental(1_000, 1_600));
    }

    @Test public void promptCopyIsSharedByCardAndNotification() {
        ToolApproval.Prompt p = new ToolApproval.Prompt("python local_mcp.py", "get_current_time", "{\"timezone\":\"UTC\"}");
        Assert.assertEquals("python local_mcp.py", p.server);
        Assert.assertEquals("get_current_time", p.tool);
        Assert.assertEquals("Allow get_current_time?", p.title());
        Assert.assertEquals("python local_mcp.py", p.shownServer);
        Assert.assertEquals("get_current_time", p.shownTool);
        Assert.assertTrue(p.shownArgs.contains("\"timezone\""));
        Assert.assertTrue(p.body().startsWith("python local_mcp.py\nget_current_time\n\n"));
        Assert.assertEquals(ToolApproval.LABEL_ONCE, ToolApproval.label(ToolApproval.CHOICE_ONCE));
        Assert.assertEquals(ToolApproval.LABEL_ALWAYS, ToolApproval.label(ToolApproval.CHOICE_ALWAYS));
        Assert.assertEquals(ToolApproval.LABEL_DENY, ToolApproval.label(ToolApproval.CHOICE_DENY));
    }

    @Test public void displayKeepsRawIdentityForGrants() {
        ToolApproval.Prompt p = new ToolApproval.Prompt("file:///python", "get_current_time", "{}");
        Assert.assertEquals("file:///python", p.server);
        Assert.assertEquals("python local_mcp.py", p.shownServer);
    }

    @Test public void toolNameDropsBidiNewlinesAndControls() {
        ToolApproval.Clean c = ToolApproval.shownTool("get\ncurrent\u202E_time\u0007");
        Assert.assertEquals("get current_time", c.text);
        Assert.assertTrue(c.changed);
        Assert.assertEquals("Allow get current_time?", ToolApproval.title("get\ncurrent\u202E_time\u0007"));
    }

    @Test public void emptyOrInvisibleToolGetsFallback() {
        Assert.assertEquals("(unnamed tool)", ToolApproval.shownTool("\u200B\u202E").text);
        Assert.assertEquals("(unnamed tool)", ToolApproval.shownTool("").text);
        Assert.assertEquals("(unnamed tool)", ToolApproval.shownTool(null).text);
    }

    @Test public void longToolNameIsCapped() {
        StringBuilder raw = new StringBuilder();
        for (int i = 0; i < ToolApproval.MAX_TOOL + 20; i++) raw.append('a');
        ToolApproval.Clean c = ToolApproval.shownTool(raw.toString());
        Assert.assertTrue(c.changed);
        Assert.assertTrue(c.text.endsWith("\u2026"));
        Assert.assertEquals(ToolApproval.MAX_TOOL + 1, c.text.codePointCount(0, c.text.length()));
    }

    @Test public void argsDropBidiAndCapCombiningMarks() {
        ToolApproval.Clean c = ToolApproval.shownArgs("{\"q\":\"safe\u202Eevil\",\"z\":\"a\u0301\u0301\u0301\u0301\"}");
        Assert.assertFalse(c.text.contains("\u202E"));
        Assert.assertFalse(c.text.contains("\u0301\u0301\u0301"));
        Assert.assertTrue(c.changed);
        ToolApproval.Prompt p = new ToolApproval.Prompt("python local_mcp.py", "echo\u202E", "{\"q\":\"ok\"}");
        Assert.assertEquals("echo\u202E", p.tool);
        Assert.assertEquals("echo", p.shownTool);
        Assert.assertTrue(p.body().contains(p.shownArgs));
        Assert.assertTrue(p.displayChanged);
        Assert.assertTrue(p.body().contains("Some characters were hidden"));
        Assert.assertFalse(p.body().contains("\u202E"));
    }

    @Test public void hugeArgsAreShortened() {
        StringBuilder raw = new StringBuilder("{\"x\":\"");
        for (int i = 0; i < ToolApproval.MAX_ARGS + 50; i++) raw.append('n');
        raw.append("\"}");
        ToolApproval.Clean c = ToolApproval.shownArgs(raw.toString());
        Assert.assertTrue(c.changed);
        Assert.assertTrue(c.text.endsWith("\u2026"));
        Assert.assertTrue(c.text.codePointCount(0, c.text.length()) <= ToolApproval.MAX_ARGS + 1);
    }
}
