package com.thinkoff.tensorfold;

import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

import android.app.Instrumentation;
import android.content.Context;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.BySelector;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;
import java.util.List;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;

/** Opt-in, real bridge and real NewTermux filesystem. Uses a new disposable project per run. */
@RunWith(AndroidJUnit4.class)
public final class CodingProjectTest {
    private CodingProvider provider;
    private CodingWorkspace ws;
    private McpSettings.Selected suite;

    private JSONObject call(String name, JSONObject args, boolean useGrants) throws Exception {
        McpSettings.Binding b = McpSettings.resolveBinding(suite, "localfrontier__" + name);
        assertNotNull(name, b);
        assertTrue(b.coding);
        StringBuilder frame = new StringBuilder("<tool_call>\n<function=").append(b.callName).append(">\n");
        java.util.Iterator<String> keys = args.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            frame.append("<parameter=").append(key).append(">\n").append(args.get(key))
                    .append("\n</parameter>\n");
        }
        String raw = frame.append("</function>\n</tool_call>").toString();
        AgentTools.Parsed parsed = AgentTools.parse(raw);
        assertEquals(1, parsed.calls.size());
        assertEquals(b.callName, parsed.calls.get(0).name);
        JSONObject validated = ConnectTools.localArguments(raw, b.callName, b.operation.getSchema());
        assertNotNull(name, validated);
        JSONObject result = provider.call(ws, name, validated, useGrants ? ws.rules(name) : null, 8192);
        ws.accept(name, result);
        return result;
    }

    private JSONObject ok(String name, JSONObject args) throws Exception {
        JSONObject result = call(name, args, false);
        assertTrue(name + " " + result, result.getBoolean("ok"));
        return result;
    }

    private JSONObject path(String path) throws Exception {
        return new JSONObject().put("path", path);
    }

    private static UiObject2 find(UiDevice device, BySelector selector) {
        UiObject2 node = device.wait(Until.findObject(selector), 8000);
        String tree = "";
        if (node == null) {
            try { tree = "\n" + AccessibilitySnapshot.capture(
                    InstrumentationRegistry.getInstrumentation().getUiAutomation()).describe(); }
            catch (Exception ignored) { tree = "\nAccessibility tree unavailable"; }
        }
        assertNotNull("Expected " + selector + " in " + device.getCurrentPackageName() + tree, node);
        return node;
    }

    private static void composer(UiDevice device, String root) throws Exception {
        find(device, By.desc("New chat")).click();
        find(device, By.desc("Project and chat tools")).click();
        find(device, By.text("Working directory")).click();
        find(device, By.desc("NewTermux directory")).setText(root);
        find(device, By.res("android", "button1")).click();
        device.waitForIdle();
        find(device, By.desc("Project and chat tools")).click();
        find(device, By.text("Chat configuration")).click();
        find(device, By.textContains(root));
        device.pressBack();
        find(device, By.desc("Project and chat tools")).click();
        find(device, By.text("Reference file…")).click();
        find(device, By.descStartsWith("Filename or glob")).setText("**/price.py");
        find(device, By.res("android", "button1")).click();
        UiObject2 directory = find(device, By.desc("Directory " + root + "/lib"));
        assertTrue("Reference results must show the full parent directory",
                directory.getContentDescription().contains(root + "/lib"));
        find(device, By.text("price.py")).click();
        UiObject2 draft = find(device, By.clazz("android.widget.EditText"));
        assertTrue(draft.getText(), draft.getText().contains(root + "/lib/price.py"));
        draft.click();
        draft.setText("@chec");
        long suggestionDeadline = android.os.SystemClock.elapsedRealtime() + 8_000;
        List<UiObject2> suggestions = device.findObjects(By.descStartsWith("File path "));
        while (suggestions.size() < 2 && android.os.SystemClock.elapsedRealtime() < suggestionDeadline) {
            Thread.sleep(200);
            suggestions = device.findObjects(By.descStartsWith("File path "));
        }
        assertTrue("Expected two filename suggestions\n" + AccessibilitySnapshot.capture(
                InstrumentationRegistry.getInstrumentation().getUiAutomation()).describe(), suggestions.size() >= 2);
        suggestions.sort(java.util.Comparator.comparingInt((UiObject2 node) -> node.getVisibleBounds().top));
        UiObject2 exactName = suggestions.get(0);
        UiObject2 broaderName = suggestions.get(1);
        assertEquals("File path check.py", exactName.getContentDescription());
        assertTrue("Exact basename must appear before a prefix match",
                exactName.getVisibleBounds().top < broaderName.getVisibleBounds().top);
        exactName.click();
        assertTrue(draft.getText(), draft.getText().contains(root + "/check.py"));
        draft.setText("");
        find(device, By.desc("Project and chat tools")).click();
        find(device, By.text("System instructions")).click();
        find(device, By.textContains("### Coding environment"));
        device.pressBack();
        find(device, By.desc("Project and chat tools")).click();
        find(device, By.text("Working directory")).click();
        find(device, By.res("android", "button3")).click();
        find(device, By.desc("Project and chat tools")).click();
        find(device, By.text("Chat and tools"));
        device.pressBack();
    }

    /** Drive the production permission card and rule editor through accessibility. */
    private void approveRead(Instrumentation instrumentation, UiDevice device) throws Exception {
        java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
        instrumentation.runOnMainSync(() -> {
            android.app.Activity activity = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).iterator().next();
            ProjectMenu menu = new ProjectMenu(activity, new android.widget.EditText(activity), provider, new CommandRules(), () -> ws,
                    next -> fail("Unexpected workspace change"), () -> true);
            ToolApproval.Prompt prompt = new ToolApproval.Prompt("NewTermux · " + ws.cwd(),
                    "read_file", "{\"path\":\"price.py\"}", true);
            android.app.Dialog card = new android.app.Dialog(activity);
            card.setContentView(ToolApproval.card(activity, prompt, null, (choice, click) -> {
                card.dismiss();
                if (ToolApproval.CHOICE_DIRECTORY.equals(choice))
                    menu.grant("read_file", () -> true, done::countDown);
            }));
            card.show();
        });
        find(device, By.desc("Always allow options")).click();
        find(device, By.text("Always allow this tool in this chat"));
        find(device, By.text(java.util.regex.Pattern.compile("(?i)directory rule.*"))).click();
        find(device, By.desc("Relative file glob")).setText("**/*.py");
        find(device, By.res("android", "button1")).click();
        assertTrue("Rule editor did not save", done.await(10, java.util.concurrent.TimeUnit.SECONDS));
        assertTrue(call("read_file", path("price.py"), true).getBoolean("ok"));
        assertEquals("APPROVAL_REQUIRED", call("read_file", path("review/notes"), true)
                .getJSONObject("error").getString("code"));
    }

    private void cycleSetup(Instrumentation instrumentation, UiDevice device, Context context) throws Exception {
        instrumentation.runOnMainSync(() -> {
            android.app.Activity activity = androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry.getInstance()
                    .getActivitiesInStage(androidx.test.runner.lifecycle.Stage.RESUMED).iterator().next();
            NewTermuxSetup.show(activity);
        });
        for (boolean expected : new boolean[]{false, true}) {
            UiObject2 toggle = find(device, By.text("Allow external apps in NewTermux"));
            assertNotEquals(expected, toggle.isChecked());
            toggle.click();
            assertTrue(device.wait(Until.hasObject(By.pkg("com.termux")), 10000));
            device.waitForIdle();
            device.executeShellCommand("am start -W -n " + context.getPackageName()
                    + "/com.thinkoff.tensorfold.ChatActivity");
            assertEquals(expected, find(device, By.text("Allow external apps in NewTermux")).isChecked());
            assertEquals(expected, NewTermuxSetup.externalAppsEffective(context));
        }
        device.pressBack();
    }

    @Test public void discoverRepairAndVerifyAcrossDirectoryChanges() throws Exception {
        assumeTrue("Pass -e project true with NewTermux set up",
                "true".equals(InstrumentationRegistry.getArguments().getString("project")));
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Context context = instrumentation.getTargetContext();
        UiDevice device = UiDevice.getInstance(instrumentation);
        device.executeShellCommand("am start -W -n " + context.getPackageName()
                + "/com.thinkoff.tensorfold.ChatActivity");
        assertNull(NewTermuxBridge.blockedReason(context));
        if ("true".equals(InstrumentationRegistry.getArguments().getString("cycleSetup")))
            cycleSetup(instrumentation, device, context);
        provider = new NewTermuxCoding(context);
        new McpSettings(context).refreshSuiteBlocking();
        suite = CodingTools.attach(context, McpSettings.selected, provider.catalog(), true);
        assertNotSame(McpSettings.selected, suite);
        String result = CodingTools.discover(suite, "search_tools", "{\"name\":\"localfrontier__edit_file\"}");
        assertEquals(1, new JSONObject(result).getJSONArray("tools").length());
        String project = "~/.cache/lf-uat-" + UUID.randomUUID();
        JSONObject opened = provider.call(null, "_open", path(project).put("create", true), null, 4096);
        assertTrue(opened.toString(), opened.getBoolean("ok"));
        ws = CodingWorkspace.restore(opened);
        assertNotNull(ws);
        String root = ws.cwd();
        assertEquals(root, ok("get_info", new JSONObject()).getString("workspace_root"));
        JSONObject probe = ok("exec_shell_command", new JSONObject().put("command",
                "for name in python git clang make cmake node cargo rg termux-chroot java javac gradle sdkmanager aapt2 adb curl termux-download; do "
                + "if command -v \"$name\" >/dev/null; then echo \"$name=yes\"; else echo \"$name=no\"; fi; done\n"
                + "for dir in .local/bin bin .cargo/bin; do case :$PATH: in "
                + "*:$HOME/$dir:*) echo \"$dir=on\";; *) echo \"$dir=off\";; esac; done\n"
                + "test \"$PWD\" = \"$(pwd)\""));
        android.util.Log.i("ProjectUAT", probe.getString("stdout").trim().replace('\n', ' '));
        ok("write_file", path("lib/price.py").put("create_only", true)
                .put("content", "def total(items):\n    return sum(items) - 1\n").put("line_ending", "crlf"));
        ok("write_file", path("check.py").put("content",
                "from lib.price import total\nassert total([])==0 and total([2,4])==6\nprint('verified')\n"));
        ok("write_file", path("checklist.py").put("content", "# A broader basename match.\n"));
        JSONObject check = new JSONObject().put("command", "python -B check.py").put("timeout", 20);
        JSONObject failed = call("exec_shell_command", check, false);
        assertTrue(failed.toString(), failed.getString("stderr").contains("AssertionError"));
        assertEquals(1, ok("grep_search", new JSONObject().put("pattern", "return sum").put("include", "*.py"))
                .getJSONArray("matches").length());
        ok("set_working_directory", path("lib"));
        assertEquals(root + "/lib", ws.cwd());
        JSONObject dir = provider.call(ws, "_grant", new JSONObject().put("directory", "."), null, 4096);
        ws.grant("edit_file", dir, "**/*.py");
        JSONObject read = ok("read_file", path("price.py"));
        assertEquals("crlf", read.getString("line_ending"));
        JSONObject edit = path("price.py").put("expected_version", read.getString("version"))
                .put("edits", new JSONArray().put(new JSONObject()
                        .put("old_text", "sum(items) - 1").put("new_text", "sum(items)")));
        assertTrue(call("edit_file", edit.put("dry_run", true), true).getString("diff").contains("+    return"));
        assertEquals("APPROVAL_REQUIRED", call("edit_file", edit.put("path", "../check.py"), true)
                .getJSONObject("error").getString("code"));
        assertTrue(call("edit_file", edit.put("path", "price.py").put("dry_run", false), true).getBoolean("ok"));
        assertEquals("VERSION_CONFLICT", call("edit_file", edit, true).getJSONObject("error").getString("code"));
        assertEquals("verified", ok("exec_shell_command", check.put("cwd", "..")).getString("stdout").trim());
        assertEquals(root + "/lib", ws.cwd());
        assertEquals("OUTSIDE_WORKSPACE", call("read_file", path("../../outside"), false)
                .getJSONObject("error").getString("code"));
        assertEquals(3, ok("file_glob_search", path("..").put("include", "**/*.py")).getJSONArray("matches").length());
        assertEquals(0, CodingWorkspace.restore(ws.location()).rules("edit_file").length());
        ok("create_directory", path("review"));
        ok("copy_file", new JSONObject().put("source", "price.py").put("destination", "review/saved.py"));
        ok("move_file", new JSONObject().put("source", "review/saved.py").put("destination", "review/base.py"));
        ok("append_file", path("review/base.py").put("content", "# tested\n"));
        ok("apply_patch", new JSONObject().put("patch",
                "--- /dev/null\n+++ b/review/notes\n@@ -0,0 +1 @@\n+verified\n"));
        assertEquals(2, ok("read_multiple_files", new JSONObject().put("paths",
                new JSONArray().put("review/base.py").put("review/notes"))).getJSONArray("files").length());
        assertEquals(2, ok("directory_tree", path("review")).getJSONArray("matches").length());
        assertEquals(9, ok("get_file_info", path("review/notes")).getInt("size"));
        if ("true".equals(InstrumentationRegistry.getArguments().getString("composer"))) {
            approveRead(instrumentation, device);
            composer(device, root);
        }
        // Remove only the known artifacts from this test's unique, verified location.
        assertTrue(root.matches(".*/\\.cache/lf-uat-[a-f0-9-]+"));
        ok("exec_shell_command", new JSONObject().put("cwd", "..").put("command",
                "python -B -c 'from pathlib import Path as P\n"
                + "for f in [\"check.py\",\"checklist.py\",\"lib/price.py\",\"lib/review/base.py\",\"lib/review/notes\"]: P(f).unlink()\n"
                + "for d in [\"lib/review\",\"lib\"]: P(d).rmdir()\nP.cwd().rmdir()'"));
    }
}
