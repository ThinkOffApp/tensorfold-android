package com.thinkoff.tensorfold;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.HashSet;

/** Answers {@code local_mcp} discovery tools against the live {@link McpSettings.Selected} suite. */
final class McpSuiteBridge {
    private McpSuiteBridge() {}

    static String listServers(Context ctx) throws Exception {
        McpSettings.Selected s = refreshSelected(ctx);
        JSONObject result = new JSONObject();
        JSONArray servers = new JSONArray();
        java.util.LinkedHashMap<String, McpSettings.Binding> first = new java.util.LinkedHashMap<>();
        java.util.LinkedHashMap<String, Integer> counts = new java.util.LinkedHashMap<>();
        for (McpSettings.Binding b : s.bindings) {
            first.putIfAbsent(b.serverName, b);
            counts.put(b.serverName, counts.getOrDefault(b.serverName, 0) + 1);
        }
        for (java.util.Map.Entry<String, McpSettings.Binding> e : first.entrySet()) {
            String name = e.getKey();
            String description = McpSettings.suiteRole(e.getValue()).replace("This server is ", "").replace('.', ' ').trim();
            servers.put(new JSONObject().put("name", name).put("namespace_prefix", name + "__")
                    .put("description", description).put("tool_count", counts.getOrDefault(name, 0)));
        }
        result.put("servers", servers);
        return result.toString();
    }

    static String listTools(Context ctx, String argsJson) throws Exception {
        JSONObject args = argsJson == null || argsJson.isEmpty() ? new JSONObject() : new JSONObject(argsJson);
        String filter = args.optString("name", "").trim();
        McpSettings.Selected s = refreshSelected(ctx);
        JSONObject result = new JSONObject();
        JSONArray tools = new JSONArray();
        for (McpSettings.Binding b : s.bindings) {
            if (!filter.isEmpty() && !filter.equalsIgnoreCase(b.serverName)) continue;
            tools.put(toolJson(s, b));
        }
        result.put("tools", tools);
        return result.toString();
    }

    static String searchTools(Context ctx, String argsJson) throws Exception {
        JSONObject args = argsJson == null || argsJson.isEmpty() ? new JSONObject() : new JSONObject(argsJson);
        String name = args.optString("name", "").trim();
        String description = args.optString("description", "").trim();
        McpSettings.Selected s = refreshSelected(ctx);
        JSONObject result = new JSONObject();
        JSONArray tools = new JSONArray();
        for (McpSettings.Binding b : s.bindings) {
            if (!name.isEmpty() && !glob(name, b.callName) && !glob(name, b.operation.getName()) && !glob(name, b.serverName)) continue;
            if (!description.isEmpty() && !glob(description, b.operation.getDescription())) continue;
            tools.put(toolJson(s, b));
        }
        result.put("tools", tools);
        return result.toString();
    }

    private static JSONObject toolJson(McpSettings.Selected s, McpSettings.Binding b) throws Exception {
        int uses = 0;
        for (McpSettings.Binding x : s.bindings) if (x.operation.getName().equals(b.operation.getName())) uses++;
        JSONObject tool = new JSONObject().put("full_name", b.callName)
                .put("bare_name", uses == 1 ? b.operation.getName() : JSONObject.NULL)
                .put("description", b.operation.getDescription())
                .put("input_schema", new JSONObject(b.operation.getSchema()));
        return tool;
    }

    private static boolean glob(String pattern, String value) {
        StringBuilder regex = new StringBuilder("(?i)^\\Q");
        for (int i=0;i<pattern.length();i++) {
            char c=pattern.charAt(i);
            if (c=='*') regex.append("\\E.*\\Q");
            else if (c=='?') regex.append("\\E.\\Q");
            else regex.append(c);
        }
        regex.append("\\E$");
        try { return value != null && value.matches(regex.toString()); }
        catch (Exception invalid) { return false; }
    }

    private static McpSettings.Selected refreshSelected(Context ctx) throws Exception {
        McpSettings.Selected s = McpSettings.selected;
        // Registration changes invalidate the snapshot. A non-null suite is current;
        // rebuilding it on every discovery call would add needless server round trips.
        if (s == null) {
            new McpSettings(ctx).refreshSuiteBlocking();
            s = McpSettings.selected;
        }
        if (s == null || s.bindings.isEmpty()) throw new IllegalStateException("MCP suite is empty");
        return s;
    }

    private static JSONArray nearbyNames(McpSettings.Selected s, String tool, int cap) throws Exception {
        JSONArray out = new JSONArray();
        String lower = tool.toLowerCase();
        for (McpSettings.Binding b : s.bindings) {
            if (out.length() >= cap) break;
            if (b.callName.toLowerCase().contains(lower) || b.operation.getName().toLowerCase().contains(lower)) {
                out.put(b.callName);
            }
        }
        return out;
    }
}
