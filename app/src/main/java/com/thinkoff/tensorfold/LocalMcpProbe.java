package com.thinkoff.tensorfold;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.LinkedHashMap;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Debug-only adb hook: {@code adb shell am broadcast -a com.thinkoff.tensorfold.MCP_PROBE}.
 * Writes {@code cache/mcp-probe.json} for {@code run-as} verification (no UI).
 */
public final class LocalMcpProbe extends BroadcastReceiver {
    static final String ACTION = "com.thinkoff.tensorfold.MCP_PROBE";
    static final String NEWTERMUX_ACTION = "com.thinkoff.tensorfold.NEWTERMUX_PROBE";
    static final String SUITE_ACTION = "com.thinkoff.tensorfold.MCP_SUITE_PROBE";
    static final String PHONE_MCP_DIAG_ACTION = "com.thinkoff.tensorfold.PHONE_MCP_DIAG";
    private static final String TAG = "LocalMcpProbe";

    /** Runs on a worker thread; used by adb {@code am start -a} and the broadcast receiver. */
    public static void runProbe(Context context) {
        final Context app = context.getApplicationContext();
        new Thread(() -> writeProbe(app, "mcp-probe.json", probeJson(app)), "mcp-probe").start();
    }

    /** githubDebug NewTermux MCP probe. {@code coding} runs real compile-and-run checks. */
    public static void runNewTermuxProbe(Context context, boolean coding) {
        final Context app = context.getApplicationContext();
        new Thread(() -> writeProbe(app, "newtermux-probe.json", newTermuxProbeJson(app, coding)), "newtermux-probe").start();
    }

    /** Lists tools from every saved MCP server (built-in stdio + phone HTTP suite). */
    public static void runSuiteProbe(Context context) {
        final Context ctx = context;
        new Thread(() -> writeProbe(ctx.getApplicationContext(), "mcp-suite-probe.json", suiteProbeJson(ctx)),
                "mcp-suite-probe").start();
    }

    /** NewTermux install/start prerequisites for local HTTP MCP servers. */
    public static void runLocalMcpDiag(Context context) {
        final Context app = context.getApplicationContext();
        new Thread(() -> writeProbe(app, "phone-mcp-diag.json", localMcpDiagJson(app)), "phone-mcp-diag").start();
    }

    static JSONObject probeJson(Context app) {
        JSONObject out = new JSONObject();
        try {
            if ((app.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0) {
                out.put("ok", false).put("error", "not debuggable");
            } else if (!"github".equals(BuildConfig.FLAVOR)) {
                out.put("ok", false).put("error", "flavor=" + BuildConfig.FLAVOR);
            } else {
                McpLink link = McpLinks.open(McpConfig.BUILTIN_SPEC, "", app);
                List<Remote.Operation> ops = link.list();
                JSONArray names = new JSONArray();
                for (Remote.Operation o : ops) names.put(o.getName());
                Remote.Operation time = null;
                for (Remote.Operation o : ops) {
                    if ("get_current_time".equals(o.getName())) {
                        time = o;
                        break;
                    }
                }
                if (time == null) time = ops.get(0);
                String result = link.invoke(time, "{\"timezone\":\"UTC\"}");
                JSONObject calls = new JSONObject();
                for (Remote.Operation op : ops) {
                    String args;
                    if ("get_current_time".equals(op.getName())) {
                        args = "{\"timezone\":\"UTC\"}";
                    } else if ("read_engine_stderr".equals(op.getName())) {
                        args = "{\"max_bytes\":4096}";
                    } else {
                        args = "{}";
                    }
                    calls.put(op.getName(), link.invoke(op, args));
                }
                out.put("ok", true).put("tools", names).put("sample", result).put("calls", calls);
            }
        } catch (Exception e) {
            Log.w(TAG, "probe failed", e);
            try {
                out.put("ok", false).put("error", e.toString());
            } catch (Exception ignored) {}
        }
        return out;
    }

    static JSONObject newTermuxProbeJson(Context app, boolean coding) {
        JSONObject out = new JSONObject();
        try {
            if ((app.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0) {
                out.put("ok", false).put("error", "not debuggable");
                return out;
            }
            if (!"github".equals(BuildConfig.FLAVOR)) {
                out.put("ok", false).put("error", "flavor=" + BuildConfig.FLAVOR);
                return out;
            }
            McpLink link = McpLinks.open(McpConfig.NEWTERMUX_SPEC, "", app);
            List<Remote.Operation> ops = link.list();
            JSONArray names = new JSONArray();
            Remote.Operation execute = null;
            for (Remote.Operation o : ops) {
                names.put(o.getName());
                if ("execute".equals(o.getName())) execute = o;
            }
            out.put("tools", names);
            out.put("commandsEnabled", NewTermuxSetup.commandsEnabled(app));
            out.put("externalAppsEnabled", NewTermuxSetup.externalAppsEnabled(app));
            if (execute == null) {
                out.put("ok", false).put("error", "execute missing");
                return out;
            }
            String blocked = NewTermuxBridge.blockedReason(app);
            if (blocked != null) {
                out.put("blocked", blocked);
                out.put("ok", !coding);
                if (coding) out.put("error", blocked);
                return out;
            }
            JSONObject calls = new JSONObject();
            calls.put("python", invokeExecute(link, execute, new JSONObject()
                .put("command", "python")
                .put("args", new JSONArray().put("-c").put("print('newtermux-python-ok')"))
                .put("background", true)
                .put("capture", true)
                .put("timeout_ms", 30000)));
            calls.put("visible", invokeExecute(link, execute, new JSONObject()
                .put("command", "python")
                .put("args", new JSONArray().put("-c").put("print('newtermux-visible-ok')"))
                .put("background", false)
                .put("capture", false)));
            if (coding) {
                String script = "mkdir -p \"$HOME/localfrontier-probe\" && "
                    + "printf '%s\\n' '#include <stdio.h>' 'int main(void){puts(\"newtermux-clang-ok\");return 0;}' "
                    + "> \"$HOME/localfrontier-probe/hello.c\" && "
                    + "clang \"$HOME/localfrontier-probe/hello.c\" -o \"$HOME/localfrontier-probe/hello\" && "
                    + "\"$HOME/localfrontier-probe/hello\"";
                calls.put("clang", invokeExecute(link, execute, new JSONObject()
                    .put("command", "bash")
                    .put("args", new JSONArray().put("-lc").put(script))
                    .put("background", true)
                    .put("capture", true)
                    .put("timeout_ms", 120000)));
            }
            out.put("calls", calls);
            boolean pythonOk = calls.getString("python").contains("newtermux-python-ok");
            boolean visibleOk = calls.getString("visible").contains("\"started\":true")
                || calls.getString("visible").contains("\"capture\":false");
            boolean clangOk = !coding || calls.getString("clang").contains("newtermux-clang-ok");
            out.put("ok", pythonOk && visibleOk && clangOk);
            if (!out.getBoolean("ok")) out.put("error", "coding check failed");
        } catch (Exception e) {
            Log.w(TAG, "newtermux probe failed", e);
            try {
                out.put("ok", false).put("error", e.toString());
            } catch (Exception ignored) {}
        }
        return out;
    }

    private static String invokeExecute(McpLink link, Remote.Operation execute, JSONObject args) throws Exception {
        return link.invoke(execute, args.toString());
    }

    static JSONObject localMcpDiagJson(Context app) {
        JSONObject out = new JSONObject();
        try {
            if ((app.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0) {
                out.put("ok", false).put("error", "not debuggable");
                return out;
            }
            if (!"github".equals(BuildConfig.FLAVOR)) {
                out.put("ok", false).put("error", "flavor=" + BuildConfig.FLAVOR);
                return out;
            }
            NewTermuxBridge.attach(app);
            String blocked = NewTermuxBridge.blockedReason(app);
            out.put("blocked", blocked == null ? JSONObject.NULL : blocked);
            if (blocked != null) {
                out.put("ok", false).put("error", blocked);
                return out;
            }
            McpLink link = McpLinks.open(McpConfig.NEWTERMUX_SPEC, "", app);
            Remote.Operation execute = null;
            for (Remote.Operation o : link.list()) {
                if ("execute".equals(o.getName())) execute = o;
            }
            if (execute == null) {
                out.put("ok", false).put("error", "execute missing");
                return out;
            }
            String raw = invokeExecute(link, execute, new JSONObject()
                .put("command", "bash")
                .put("args", new JSONArray().put("-lc").put(LocalMcpServers.diagScript()))
                .put("background", true)
                .put("capture", true)
                .put("timeout_ms", 120000));
            out.put("run", new JSONObject(raw));
            int code = new JSONObject(raw).optInt("exitCode", -1);
            String merged = new JSONObject(raw).optString("stdout", "") + "\n"
                + new JSONObject(raw).optString("stderr", "");
            out.put("stdout", merged.trim());
            out.put("ok", code == 0);
            if (code != 0) out.put("error", "diag exit " + code);
        } catch (Exception e) {
            Log.w(TAG, "phone mcp diag failed", e);
            try {
                out.put("ok", false).put("error", e.toString());
            } catch (Exception ignored) {}
        }
        return out;
    }

    static boolean discoveryComplete(JSONObject queries) {
        return complete(queries.optJSONObject("list_servers"), "servers")
                && complete(queries.optJSONObject("list_tools"), "tools")
                && complete(queries.optJSONObject("search_tools"), "tools");
    }

    private static boolean complete(JSONObject result, String array) {
        if (result == null || result.optJSONArray(array) == null || result.optBoolean("incomplete")
                || result.has("error")) return false;
        JSONObject errors = result.optJSONObject("errors");
        return !result.has("errors") || (errors != null && errors.length() == 0);
    }

    static JSONObject suiteProbeJson(Context context) {
        JSONObject out = new JSONObject();
        try {
            Context app = context.getApplicationContext();
            if ((app.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0) {
                out.put("ok", false).put("error", "not debuggable");
                return out;
            }
            if (!"github".equals(BuildConfig.FLAVOR)) {
                out.put("ok", false).put("error", "flavor=" + BuildConfig.FLAVOR);
                return out;
            }
            if (!(context instanceof Activity)) {
                out.put("ok", false).put("error", "suite probe needs activity context");
                return out;
            }
            Activity activity = (Activity) context;
            McpSettings settings = new McpSettings(activity);
            JSONArray servers = new JSONArray();
            int discovered = 0;
            settings.refreshSuiteBlocking();
            McpSettings.Selected suite = McpSettings.selected;
            LinkedHashMap<String, JSONObject> rows = new LinkedHashMap<>();
            for (McpSettings.Binding binding : suite.bindings) {
                JSONObject row = rows.get(binding.serverName);
                if (row == null) {
                    row = new JSONObject().put("name", binding.serverName).put("toolCount", 0)
                            .put("toolsSample", new JSONArray()).put("ok", true);
                    rows.put(binding.serverName, row);
                }
                row.put("toolCount", row.optInt("toolCount") + 1);
                if (row.getJSONArray("toolsSample").length() < 8)
                    row.getJSONArray("toolsSample").put(binding.operation.getName());
            }
            for (JSONObject row : rows.values()) { servers.put(row); discovered++; }
            out.put("servers", servers);
            out.put("liveProviderCount", servers.length());
            out.put("liveToolCount", suite.bindings.size());
            out.put("discoveredCount", discovered);
            out.put("internalNewTermuxBridgeExposed", false);
            McpLink local = McpLinks.open(McpConfig.BUILTIN_SPEC, "", activity);
            JSONObject discovery = new JSONObject();
            for (Remote.Operation op : local.list()) {
                if ("list_tool_providers".equals(op.getName()) || "list_servers".equals(op.getName()))
                    discovery.put("list_servers", new JSONObject(local.invoke(op, "{}")));
                else if ("list_tools".equals(op.getName()))
                    discovery.put("list_tools", new JSONObject(local.invoke(op, "{}")));
                else if ("search_tools".equals(op.getName()))
                    discovery.put("search_tools", new JSONObject(local.invoke(op, "{\"name\":\"socket__*\"}")));
            }
            out.put("discoveryQueries", discovery);
            boolean complete = discoveryComplete(discovery);
            out.put("discoveryQueriesOk", complete);
            JSONArray searches = discovery.optJSONObject("search_tools") == null ? new JSONArray()
                    : discovery.getJSONObject("search_tools").optJSONArray("tools");
            out.put("socketSearchCount", searches == null ? 0 : searches.length());
            out.put("ok", complete && suite.namesComplete && suite.errors.isEmpty());
        } catch (Exception e) {
            Log.w(TAG, "suite probe failed", e);
            try {
                out.put("ok", false).put("error", e.toString());
            } catch (Exception ignored) {}
        }
        return out;
    }

    static void writeProbe(Context app, JSONObject out) {
        writeProbe(app, "mcp-probe.json", out);
    }

    static void writeProbe(Context app, String name, JSONObject out) {
        try {
            File f = new File(app.getCacheDir(), name);
            try (FileOutputStream stream = new FileOutputStream(f)) {
                stream.write(out.toString(2).getBytes(StandardCharsets.UTF_8));
            }
            Log.i(TAG, "wrote " + f + " ok=" + out.optBoolean("ok"));
        } catch (Exception e) {
            Log.w(TAG, "write failed", e);
        }
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        String action = intent.getAction();
        if (!ACTION.equals(action) && !NEWTERMUX_ACTION.equals(action) && !SUITE_ACTION.equals(action)) return;
        final boolean coding = intent.getBooleanExtra("coding", false);
        final PendingResult pending = goAsync();
        new Thread(() -> {
            Context app = context.getApplicationContext();
            if (NEWTERMUX_ACTION.equals(action)) writeProbe(app, "newtermux-probe.json", newTermuxProbeJson(app, coding));
            else if (SUITE_ACTION.equals(action)) writeProbe(app, "mcp-suite-probe.json", suiteProbeJson(context));
            else writeProbe(app, "mcp-probe.json", probeJson(app));
            pending.finish();
        }, "mcp-probe-rcv").start();
    }
}
