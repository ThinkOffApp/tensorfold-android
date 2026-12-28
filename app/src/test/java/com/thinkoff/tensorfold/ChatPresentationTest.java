package com.thinkoff.tensorfold;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public final class ChatPresentationTest {
    @Test public void rawPreservesWhitespaceAndDoesNotExposeThoughts() throws Exception {
        String result = "{\"html\":  \"<b>literal</b>\"}\n";
        JSONObject args = new JSONObject().put("limit", 1);
        ChatDetails d = new ChatDetails("private", "provider__read", args, result);
        assertEquals("provider__read\n{\"limit\":1}\n" + result, d.display(true));
        assertTrue(d.display(false).contains("MCP · read"));
        assertTrue(d.display(false).contains("\"limit\": 1"));
        assertTrue(d.display(false).contains("\n"));
        assertEquals(result, d.result);
        assertEquals("{\"limit\":1}", args.toString());
    }

    @Test public void reminderFollowsAllInstructionsUnlessOptedOut() {
        PromptTemplates p = new PromptTemplates("body", " Sam ", false);
        String prompt = "body\ntool instructions";
        assertEquals(prompt, p.finish(prompt, false));
        assertTrue(p.finish(prompt, true).startsWith(prompt + "\n\nAsk Sam for explicit permission"));
        assertEquals(prompt, new PromptTemplates("body", "", true).finish(prompt, true));
        assertTrue(new PromptTemplates("", "", false).finish("", true).startsWith("Ask the operator"));
    }
}
