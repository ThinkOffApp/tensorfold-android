package com.thinkoff.tensorfold;

import static org.junit.Assert.*;

import android.app.Instrumentation;
import android.os.SystemClock;
import android.widget.EditText;
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry;
import androidx.test.runner.lifecycle.Stage;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.Callable;
import org.json.JSONArray;
import org.json.JSONObject;

/** Opt-in model trial. Only the fixture file and local discovery may be approved. */
final class LiveCoderEdit {
    private final Instrumentation inst;
    private final UiDevice device;
    private static final String FILE = "price.py";
    private static final String BEFORE = "def total(items):\n    return sum(items) - 1\n";
    private static final String AFTER = "def total(items):\n    return sum(items)\n";

    LiveCoderEdit(Instrumentation inst, UiDevice device) {
        this.inst = inst;
        this.device = device;
    }

    private <T> T main(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        inst.runOnMainSync(task);
        return task.get();
    }

    private static Object field(Object owner, String name) throws Exception {
        java.lang.reflect.Field f = owner.getClass().getDeclaredField(name);
        f.setAccessible(true);
        return f.get(owner);
    }

    private static void invoke(ChatActivity activity, String method, CodingWorkspace... workspace) throws Exception {
        java.lang.reflect.Method m = workspace.length == 0 ? ChatActivity.class.getDeclaredMethod(method)
                : ChatActivity.class.getDeclaredMethod(method, CodingWorkspace.class);
        m.setAccessible(true);
        m.invoke(activity, (Object[]) workspace);
    }

    private static void log(String text) {
        android.util.Log.i("LiveCoderEdit", text);
    }

    void run() throws Exception {
        ChatActivity activity = main(() -> (ChatActivity) ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED).iterator().next());
        assertTrue(EngineSetup.coderMode(activity));
        assertFalse(main(() -> (Boolean) field(activity, "busy")));
        assertTrue(main(() -> ((EditText) field(activity, "input")).length() == 0));
        NewTermuxCoding provider = new NewTermuxCoding(activity);
        new McpSettings(activity).refreshSuiteBlocking();
        String root = "~/.cache/lf-edit-" + UUID.randomUUID();
        JSONObject opened = provider.call(null, "_open", new JSONObject().put("path", root)
                .put("create", true), null, 4096);
        CodingWorkspace ws = CodingWorkspace.restore(opened);
        assertNotNull(opened.toString(), ws);
        JSONObject file = new JSONObject().put("path", FILE);
        assertTrue(provider.call(ws, "write_file", new JSONObject(file.toString()).put("create_only", true)
                .put("content", BEFORE), null, 4096).getBoolean("ok"));
        String effort = "reasoning." + ModelSpec.current(activity).id + ".coder";
        android.content.SharedPreferences prefs = activity.getPreferences(0);
        String previous = prefs.getString(effort, null);
        try {
            prefs.edit().putString(effort, "Low").apply();
            main(() -> {
                invoke(activity, "clearChat");
                invoke(activity, "changeProject", ws);
                EditText input = (EditText) field(activity, "input");
                input.setText("Use edit_file to fix the off-by-one error in price.py. "
                        + "total(items) should return the sum of the items. Verify by reading the file. "
                        + "Use only read_file, edit_file and tool discovery.");
                invoke(activity, "submit");
                return null;
            });
            long deadline = SystemClock.elapsedRealtime() + 600000;
            boolean inspected = false;
            while (SystemClock.elapsedRealtime() < deadline) {
                if (!inspected) {
                    String raw = main(() -> ((JSONArray) field(activity, "lastRequestContext")).toString());
                    JSONObject first = new JSONArray(raw).optJSONObject(0);
                    if (first != null) {
                        String text = first.getString("content");
                        JSONArray tools = first.getJSONArray("lab_tools");
                        log("Initial prompt " + text.length() + " chars, " + tools.length() + " schemas");
                        assertFalse(text.contains("localfrontier__edit_file"));
                        assertEquals("Low", main(() -> field(activity, "turnEffort")));
                        assertTrue(text.contains("## Demand-loaded tool registry"));
                        assertTrue(text.contains("edit_file"));
                        assertFalse(text.contains("old_text"));
                        assertFalse(tools.toString().contains("localfrontier__edit_file"));
                        inspected = true;
                    }
                }
                Object pending = main(() -> field(activity, "pendingToolApproval"));
                if (pending != null) {
                    ToolApproval.Prompt p = (ToolApproval.Prompt) field(pending, "prompt");
                    log("Requested " + p.tool + " " + p.args);
                    boolean safe = p.project && ("edit_file".equals(p.tool) || "read_file".equals(p.tool))
                            && FILE.equals(new JSONObject(p.args).optString("path"));
                    if (!p.project && ("search_tools".equals(p.tool) || "list_tools".equals(p.tool)
                            || "list_tool_providers".equals(p.tool)))
                        safe = McpConfig.isInProcess(p.server);
                    Thread.sleep(3000);
                    UiObject2 button = device.findObject(By.text(safe ? "Allow once" : "Deny once"));
                    assertNotNull("No approval button for " + p.tool, button);
                    assertSame(pending, main(() -> field(activity, "pendingToolApproval")));
                    button.click();
                    assertTrue("Unexpected tool or path " + p.tool, safe);
                    Thread.sleep(500);
                } else if (inspected && !main(() -> (Boolean) field(activity, "busy"))) {
                    break;
                }
                Thread.sleep(250);
            }
            assertTrue("No request", inspected);
            assertFalse("Turn timeout", main(() -> (Boolean) field(activity, "busy")));
            JSONArray history = new JSONArray(main(() -> field(activity, "history").toString()));
            boolean edited = false;
            for (int i = 1; i < history.length(); i++) {
                JSONObject message = history.getJSONObject(i);
                JSONArray calls = message.optJSONArray("tool_calls");
                if (calls == null) continue;
                for (int k = 0; k < calls.length(); k++) {
                    JSONObject fn = calls.getJSONObject(k).getJSONObject("function");
                    log("Dispatched " + fn);
                    if (fn.getString("name").endsWith("__edit_file")) edited = true;
                }
            }
            JSONObject result = provider.call(ws, "read_file", file, null, 4096);
            assertEquals(AFTER, result.getString("content"));
            assertTrue("Missing edit_file call", edited);
        } finally {
            prefs.edit().putString(effort, previous).apply();
            if (ws.root.endsWith(root.substring(1)) && ws.root.matches(".*/[.]cache/lf-edit-[a-f0-9-]+")
                    && !main(() -> (Boolean) field(activity, "busy"))) {
                main(() -> { invoke(activity, "changeProject", (CodingWorkspace) null); return null; });
                JSONObject cleanup = provider.call(ws, "exec_shell_command", new JSONObject().put("command",
                        "python -B -c 'from pathlib import Path as P; P(\"price.py\").unlink(); P.cwd().rmdir()'"),
                        null, 4096);
                log("Cleanup " + cleanup.optBoolean("ok"));
            }
        }
    }
}
