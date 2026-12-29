package com.thinkoff.tensorfold;

import org.junit.Assert;
import org.junit.Test;

public class PromptDocumentTest {
    @Test public void generatedPromptIsVisibleButOnlyUserTextSurvivesImport() {
        String user = "Do the requested work.";
        String complete = PromptDocument.forEditor(user,
                user + "\n\n### MCP discovery tools\nUse search_tools.", "Qwen4", "Coder");
        Assert.assertTrue(complete.contains("### MCP discovery tools"));
        Assert.assertTrue(complete.contains("BEGIN LOCALFRONTIER-GENERATED PROMPT for Qwen4 · Coder"));
        Assert.assertEquals(user, PromptDocument.userText(complete));
    }

    @Test public void textOutsideManagedBlockIsPreserved() {
        String document = PromptDocument.forEditor("Base instructions.",
                "Base instructions.\n\nGenerated tool catalog.", "LFM", "Chat")
                + "\n\nAdd my own ending.";
        Assert.assertEquals("Base instructions.\n\nAdd my own ending.", PromptDocument.userText(document));
    }

    @Test public void rebuildRefreshesGeneratedBlockAndKeepsBothUserSections() {
        String original = PromptDocument.forEditor("Before.", "Before.\nOld tools.", "Qwen4", "Chat")
                + "\n\nAfter.";
        String rebuilt = PromptDocument.rebuild(original, "Before.\nNew tools.", "Qwen4", "Coder");
        Assert.assertTrue(rebuilt.contains("New tools."));
        Assert.assertFalse(rebuilt.contains("Old tools."));
        Assert.assertTrue(rebuilt.contains("for Qwen4 · Coder"));
        Assert.assertEquals("Before.\n\nAfter.", PromptDocument.userText(rebuilt));
    }

    @Test public void malformedManagedBlockIsPreservedInsteadOfDroppingUserText() {
        String malformed = "Keep this.\n# BEGIN LOCALFRONTIER-GENERATED PROMPT\nMaybe user-authored.";
        Assert.assertEquals(malformed, PromptDocument.userText(malformed));
    }
}
