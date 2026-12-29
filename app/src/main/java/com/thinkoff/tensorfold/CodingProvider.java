package com.thinkoff.tensorfold;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;
import java.util.zip.DeflaterOutputStream;
import org.json.JSONArray;
import org.json.JSONObject;

/** Private adapter. Only a registered coding binding can dispatch a model operation. */
interface CodingProvider {
    JSONArray catalog() throws Exception;
    JSONObject call(CodingWorkspace workspace, String name, JSONObject arguments,
                    JSONArray rules, int budget) throws Exception;
}

final class NewTermuxCoding implements CodingProvider {
    static final int MAX_ARGS = 96 * 1024;
    static final int MAX_RESULT = 24 * 1024;
    private final Context app;
    private volatile String script;
    private JSONArray tools;

    NewTermuxCoding(Context context) {
        app = context.getApplicationContext();
        NewTermuxBridge.attach(app);
    }

    private String asset(String name) throws Exception {
        try (InputStream in = app.getAssets().open("coding/" + name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            for (int n; (n = in.read(buffer)) != -1;) out.write(buffer, 0, n);
            return out.toString("UTF-8");
        }
    }

    @Override public synchronized JSONArray catalog() throws Exception {
        if (tools == null) tools = new JSONArray(asset("tools.json"));
        return tools;
    }

    private synchronized String program() throws Exception {
        if (script == null) {
            ByteArrayOutputStream compressed = new ByteArrayOutputStream();
            try (DeflaterOutputStream zip = new DeflaterOutputStream(compressed)) {
                zip.write(asset("worker.py").getBytes(StandardCharsets.UTF_8));
            }
            String table = Base64.getEncoder().encodeToString(catalog().toString().getBytes(StandardCharsets.UTF_8));
            script = "import base64,zlib\nCATALOG=base64.b64decode('" + table
                    + "')\nexec(zlib.decompress(base64.b64decode('"
                    + Base64.getEncoder().encodeToString(compressed.toByteArray()) + "')))";
        }
        return script;
    }

    @Override public JSONObject call(CodingWorkspace workspace, String name, JSONObject arguments,
                                     JSONArray rules, int budget) throws Exception {
        String token = UUID.randomUUID().toString().replace("-", "");
        JSONObject request = workspace == null ? new JSONObject() : workspace.location();
        request.put("operation", name).put("arguments", arguments).put("rules", rules)
                .put("token", token).put("budget", Math.min(MAX_RESULT, Math.max(2048, budget)));
        boolean shell = CodingWorkspace.SHELL.equals(name);
        if (shell || "get_info".equals(name))
            request.put("command_config", CommandEnvironment.config(app));
        if ("_install_wrapper".equals(name))
            request.put("wrapper_source", asset("localfrontier-command-wrapper"));
        int seconds = shell ? Math.max(1, Math.min(600, arguments.optInt("timeout", 60))) : 0;
        try {
            JSONObject result = send(request, (seconds + 45) * 1000);
            if ("get_info".equals(name) && result.optBoolean("ok"))
                result.put("model", ConnectServer.modelInfo(app));
            return result;
        } catch (InterruptedException e) {
            // The original worker owns both pipes and reaps its process group.
            // Release the interrupted caller without waiting for the second
            // NewTermux result broadcast. Cancellation is tied to this UUID.
            if (shell) new Thread(() -> cancel(token), "Project-cancel").start();
            Thread.currentThread().interrupt();
            throw e;
        }
    }

    private void cancel(String token) {
        try {
            JSONObject result = send(new JSONObject().put("operation", "_cancel").put("arguments", new JSONObject())
                    .put("token", token).put("budget", 2048), 5000);
            if (!result.optBoolean("ok")) throw new IllegalStateException();
        } catch (Exception ignored) {
            android.util.Log.w("TensorFold", "Could not confirm command cancellation");
        }
    }

    private JSONObject send(JSONObject request, int timeout) throws Exception {
        // Feed untrusted arguments exclusively through stdin. No project imports or user startup hooks.
        JSONObject payload = new JSONObject().put("command", "python").put("background", true)
                .put("capture", true).put("timeout_ms", timeout).put("stdin", request.toString())
                .put("args", new JSONArray().put("-I").put("-S").put("-c").put(program()));
        JSONObject result = new JSONObject(NewTermuxBridge.executeJson(payload.toString()));
        if (result.optBoolean("timedOut"))
            throw new IllegalStateException("No NewTermux response. Check for partial changes before retrying.");
        if (result.has("error") || result.optInt("exitCode", -1) != 0 || result.optInt("err", -1) > 0)
            throw new IllegalStateException(result.optString("error", result.optString("errmsg",
                    "NewTermux could not start the coding worker. Check Python and external commands.")));
        try {
            JSONObject output = new JSONObject(result.getString("stdout"));
            output.getBoolean("ok");
            return output;
        } catch (org.json.JSONException bad) {
            throw new IllegalStateException("NewTermux returned incomplete output. Verify changes before retrying.");
        }
    }
}
