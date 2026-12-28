package com.thinkoff.tensorfold;

import org.json.JSONObject;
import org.junit.Test;
import static org.junit.Assert.*;

public class CommandRulesTest {
    private static CommandRules.Request request(String cmd) throws Exception {
        return new CommandRules.Request("provider", "run", new JSONObject().put("command", cmd).toString(), null);
    }

    @Test public void matchesWholeSimpleCommandOnly() throws Exception {
        CommandRules rules = new CommandRules();
        CommandRules.Request first = request("git diff src/One.java");
        assertTrue(first.matches(first.suggestion()));
        assertFalse(first.matches("git diff"));
        assertFalse(first.matches("* diff src/One.java"));
        rules.grant(first, "git diff src/*.java", false);
        assertTrue(rules.allows(request("git diff src/Two.java")));
        for (String arg : new String[]{"../file.java", "x.java; echo", "x.java && echo", "x.java\nid",
                "$(id).java", "x*.java", "x.java > out", "a.java extra", "b/z.java", "'foo'.java", "x.Java"})
            assertFalse(arg, rules.allows(request("git diff src/" + arg)));
        assertFalse(request("git diff --help").matches("git diff *"));
        assertFalse(request("git status\n").matches("git status"));
        String args = "{\"command\":\"git diff src/Two.java\"";
        for (String extra : new String[]{"\"env\":{\"PATH\":\"/tmp\"}", "\"cwd\":\"..\"",
                "\"stdin\":\"data\"", "\"script\":\"x\"", "\"args\":[\"more\"]"})
            assertFalse(rules.allows(new CommandRules.Request("provider", "run", args + "," + extra + "}", null)));
        assertFalse(rules.allows(new CommandRules.Request("other", "run", args + "}", null)));
        assertFalse(rules.allows(new CommandRules.Request("provider", "exec", args + "}", null)));
        assertFalse(rules.allows(new CommandRules.Request("provider", "run",
                "{\"argv\":[\"git\",\"diff\",\"src/One.java\"]}", null)));
        assertTrue(CommandRules.commandTool("exec_shell_command", "{}"));
        assertTrue(CommandRules.commandTool("run", "{}"));
        assertTrue(CommandRules.commandTool("custom", "{\"argv\":[]}"));
        assertFalse(CommandRules.commandTool("read_file", "{\"path\":\"cmd\"}"));
    }

    @Test public void unrestrictedNeedsExplicitConsentInEachChat() throws Exception {
        CommandRules rules = new CommandRules();
        CommandRules.Request first = request("git status && echo ready");
        assertEquals("", first.suggestion());
        assertThrows(IllegalArgumentException.class, () -> rules.grant(first, "", false));
        assertFalse(rules.allows(first));
        assertTrue(rules.needsWarning(""));
        rules.grant(first, "", true);
        assertTrue(rules.allows(request("other && command")));
        rules.revoke(0);
        assertFalse(rules.allows(first));
        assertFalse(rules.needsWarning(""));
        rules.clear();
        assertTrue(rules.needsWarning(""));
    }

    @Test public void projectRulesExpireOnCwdAndProjectChange() throws Exception {
        JSONObject location = new JSONObject().put("provider", "newtermux").put("workspace_root", "/p")
                .put("identity", "1:2").put("cwd", "/p");
        CodingWorkspace workspace = CodingWorkspace.restore(location);
        String args = "{\"command\":\"make all\"}";
        CommandRules.Request first = new CommandRules.Request("", CodingWorkspace.SHELL, args, workspace);
        CommandRules rules = new CommandRules();
        rules.grant(first, "make all", false);
        assertTrue(rules.allows(first));
        assertFalse(rules.allows(new CommandRules.Request("", CodingWorkspace.SHELL, args, CodingWorkspace.restore(location))));
        workspace.accept("set_working_directory", new JSONObject().put("ok", true).put("cwd", "/p/sub"));
        assertFalse(rules.allows(new CommandRules.Request("", CodingWorkspace.SHELL, args, workspace)));
        rules.clearProject();
        assertFalse(rules.allows(first));
    }
}
