package com.thinkoff.tensorfold;

import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Sends one NewTermux {@code RUN_COMMAND}. Permissions stay off until setup turns them on.
 * A missing PendingIntent means the caller chose not to take the output.
 */
public final class NewTermuxBridge {
    static final String PACKAGE = "com.termux";
    static final String PERMISSION = "com.termux.permission.RUN_COMMAND";
    static final String PREFIX_BIN = "/data/data/com.termux/files/usr/bin/";
    private static final String ACTION = "com.termux.RUN_COMMAND";
    private static final String SERVICE = "com.termux.app.RunCommandService";
    private static final String RESULT_ACTION = "com.thinkoff.tensorfold.NEWTERMUX_RESULT";

    private static volatile Context app;
    private static final AtomicInteger NEXT = new AtomicInteger(1);
    private static final ConcurrentHashMap<Integer, Wait> WAITS = new ConcurrentHashMap<>();

    private NewTermuxBridge() {}

    static void attach(Context context) {
        if (context != null) app = context.getApplicationContext();
    }

    /** Called from {@code newtermux_mcp.execute}. */
    public static String executeJson(String payload) throws Exception {
        Context ctx = app;
        if (ctx == null) throw new IllegalStateException("NewTermux bridge is not attached");
        JSONObject in = new JSONObject(payload);
        String blocked = blockedReason(ctx);
        if (blocked != null) throw new IllegalStateException(blocked);

        String command = resolveCommand(in.getString("command"));
        JSONArray args = in.optJSONArray("args");
        boolean background = in.optBoolean("background", false);
        boolean capture = in.optBoolean("capture", true);
        int timeout = in.optInt("timeout_ms", 60000);

        Intent intent = new Intent(ACTION);
        intent.setClassName(PACKAGE, SERVICE);
        intent.putExtra("com.termux.RUN_COMMAND_PATH", command);
        if (args != null && args.length() > 0) {
            String[] argv = new String[args.length()];
            for (int i = 0; i < argv.length; i++) argv[i] = args.getString(i);
            intent.putExtra("com.termux.RUN_COMMAND_ARGUMENTS", argv);
        }
        if (in.has("workdir")) intent.putExtra("com.termux.RUN_COMMAND_WORKDIR", in.getString("workdir"));
        if (in.has("stdin")) intent.putExtra("com.termux.RUN_COMMAND_STDIN", in.getString("stdin"));
        intent.putExtra("com.termux.RUN_COMMAND_BACKGROUND", background);
        intent.putExtra("com.termux.RUN_COMMAND_COMMAND_LABEL", "LocalFrontier");
        if (!background) {
            // 0 brings NewTermux forward only when that app already has Draw over other apps.
            // 2 selects the session and leaves LocalFrontier in front.
            intent.putExtra("com.termux.RUN_COMMAND_SESSION_ACTION", NewTermuxSetup.overlayGranted(ctx) ? "0" : "2");
        }

        int id = 0;
        Wait wait = null;
        if (capture) {
            id = NEXT.getAndIncrement();
            wait = new Wait();
            WAITS.put(id, wait);
            Intent callback = new Intent(ctx, NewTermuxResultReceiver.class);
            callback.setAction(RESULT_ACTION);
            callback.setData(Uri.parse("newtermux://result/" + id));
            callback.putExtra("newtermux_id", id);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 31) flags |= PendingIntent.FLAG_MUTABLE;
            PendingIntent pending = PendingIntent.getBroadcast(ctx, id, callback, flags);
            intent.putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", pending);
        }

        try {
            if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(intent);
            else ctx.startService(intent);
        } catch (Exception first) {
            try {
                ctx.startService(intent);
            } catch (Exception e) {
                if (capture) WAITS.remove(id);
                throw e;
            }
        }

        JSONObject out = new JSONObject();
        out.put("background", background);
        out.put("capture", capture);
        out.put("command", command);
        if (!capture) {
            out.put("started", true);
            if (background) {
                out.put("note", "Command started in the background. Output was not collected.");
            } else if (NewTermuxSetup.overlayGranted(ctx)) {
                out.put("note", "Command started in a NewTermux session. Output was left on that terminal.");
            } else {
                out.put("note", "Command started in a NewTermux session. Open NewTermux to watch it. Draw over other apps is off, so NewTermux was not brought forward.");
            }
            return out.toString();
        }

        boolean finished;
        try { finished = wait.done.await(timeout, TimeUnit.MILLISECONDS); }
        finally { WAITS.remove(id); }
        if (!finished || wait.result == null) {
            out.put("started", true);
            out.put("timedOut", true);
            out.put("note", background
                ? "NewTermux did not return output before the timeout."
                : "NewTermux did not return output before the timeout. A foreground command starts when its terminal is shown. Open NewTermux if the session is waiting.");
            return out.toString();
        }
        return resultJson(out, wait.result);
    }

    static void onResult(Intent intent) {
        if (intent == null) return;
        int id = intent.getIntExtra("newtermux_id", 0);
        if (id == 0 && intent.getData() != null) {
            String last = intent.getData().getLastPathSegment();
            try { id = Integer.parseInt(last); } catch (Exception ignored) {}
        }
        Wait wait = WAITS.get(id);
        if (wait == null) return;
        wait.result = intent;
        wait.done.countDown();
    }

    static String blockedReason(Context ctx) {
        if (!NewTermuxSetup.commandsEnabled(ctx)) {
            return "NewTermux commands are off. Turn them on in Settings, MCP servers, Set up NewTermux.";
        }
        if (!NewTermuxSetup.installed(ctx)) {
            return "NewTermux is not installed. Install it from Set up NewTermux.";
        }
        if (ctx.checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            return "NewTermux command permission is off. Grant it in Set up NewTermux.";
        }
        if (!NewTermuxSetup.externalAppsEnabled(ctx)) {
            return "NewTermux external apps are off. In Set up NewTermux, turn on Allow external apps and grant folder access to NewTermux home (not Downloads). RUN_COMMAND needs allow-external-apps in ~/.termux/termux.properties.";
        }
        if (!NewTermuxSetup.externalAppsEffective(ctx)) {
            return "allow-external-apps is not true in NewTermux ~/.termux/termux.properties. In Set up NewTermux, turn Allow external apps off and on, grant NewTermux home in the folder picker, then confirm with termux-reload-settings.";
        }
        return null;
    }

    static String resolveCommand(String command) {
        String c = command.trim();
        if (c.indexOf('\0') >= 0) throw new IllegalArgumentException("command is invalid");
        if (c.startsWith("/")) {
            if (c.contains("..")) throw new IllegalArgumentException("command path is invalid");
            return c;
        }
        if (c.contains("/") || c.contains("..")) throw new IllegalArgumentException("command must be a name or an absolute path");
        return PREFIX_BIN + c;
    }

    private static String resultJson(JSONObject out, Intent intent) throws Exception {
        Bundle bundle = intent.getBundleExtra("result");
        if (bundle == null) {
            out.put("error", "NewTermux returned no result");
            return out.toString();
        }
        out.put("stdout", bundle.getString("stdout", ""));
        out.put("stderr", bundle.getString("stderr", ""));
        out.put("exitCode", bundle.getInt("exitCode", -1));
        out.put("err", bundle.getInt("err", -1));
        String errmsg = bundle.getString("errmsg", "");
        if (errmsg != null && !errmsg.isEmpty()) out.put("errmsg", errmsg);
        if (bundle.containsKey("stdout_original_length")) {
            out.put("stdoutOriginalLength", bundle.get("stdout_original_length"));
        }
        return out.toString();
    }

    private static final class Wait {
        final CountDownLatch done = new CountDownLatch(1);
        volatile Intent result;
    }
}
