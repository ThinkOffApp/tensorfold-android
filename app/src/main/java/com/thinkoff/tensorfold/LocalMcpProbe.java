package com.thinkoff.tensorfold;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.util.Log;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Debug-only adb hook: {@code adb shell am broadcast -a com.thinkoff.tensorfold.MCP_PROBE}.
 * Writes {@code cache/mcp-probe.json} for {@code run-as} verification (no UI).
 */
public final class LocalMcpProbe extends BroadcastReceiver {
    static final String ACTION = "com.thinkoff.tensorfold.MCP_PROBE";
    private static final String TAG = "LocalMcpProbe";

    /** Runs on a worker thread; used by adb {@code am start -a} and the broadcast receiver. */
    public static void runProbe(Context context) {
        final Context app = context.getApplicationContext();
        new Thread(() -> writeProbe(app, probeJson(app)), "mcp-probe").start();
    }

    static JSONObject probeJson(Context app) {
        JSONObject out = new JSONObject();
        try {
            if ((app.getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) == 0) {
                out.put("ok", false).put("error", "not debuggable");
            } else if (!"github".equals(BuildConfig.FLAVOR)) {
                out.put("ok", false).put("error", "flavor=" + BuildConfig.FLAVOR);
            } else {
                McpLink link = McpLinks.open("local://python", "", app);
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

    static void writeProbe(Context app, JSONObject out) {
        try {
            File f = new File(app.getCacheDir(), "mcp-probe.json");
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
        if (intent == null || !ACTION.equals(intent.getAction())) return;
        final PendingResult pending = goAsync();
        new Thread(() -> {
            writeProbe(context.getApplicationContext(), probeJson(context.getApplicationContext()));
            pending.finish();
        }, "mcp-probe-rcv").start();
    }
}