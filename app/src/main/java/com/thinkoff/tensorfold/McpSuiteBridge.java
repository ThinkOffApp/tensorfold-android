package com.thinkoff.tensorfold;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

/** Answers {@code local_mcp} discovery tools against the live {@link McpSettings.Selected} suite. */
final class McpSuiteBridge {
    private McpSuiteBridge() {}

    static String describeMcpTool(Context ctx, String argsJson) throws Exception {
        JSONObject args = argsJson == null || argsJson.isEmpty() ? new JSONObject() : new JSONObject(argsJson);
        String tool = args.optString("tool", "").trim();
        if (tool.isEmpty()) throw new IllegalArgumentException("tool is required");
        McpSettings.Selected s = ensureSelected(ctx);
        McpSettings.Binding b = McpSettings.resolveBinding(s, tool);
        if (b == null) {
            JSONObject miss = new JSONObject().put("ok", false).put("tool", tool)
                .put("error", "No enabled MCP tool with that name. Try list_mcp_tools with a provider filter.")
                .put("hints", nearbyNames(s, tool, 12));
            return miss.toString();
        }
        JSONObject fn = McpSettings.toolEntry(b).getJSONObject("function");
        return new JSONObject().put("ok", true).put("name", b.callName)
            .put("provider", McpSettings.serverSlug(b.link == null ? "" : b.link.getUrl()))
            .put("mcp_name", b.operation.getName())
            .put("description", fn.optString("description"))
            .put("parameters", fn.optJSONObject("parameters")).toString();
    }

    static String listMcpTools(Context ctx, String argsJson) throws Exception {
        JSONObject args = argsJson == null || argsJson.isEmpty() ? new JSONObject() : new JSONObject(argsJson);
        String provider = args.optString("provider", "").trim().toLowerCase();
        McpSettings.Selected s = ensureSelected(ctx);
        JSONArray tools = new JSONArray();
        for (McpSettings.Binding b : s.bindings) {
            if (McpSettings.isDiscoveryTool(b)) continue;
            String slug = McpSettings.serverSlug(b.link == null ? "" : b.link.getUrl());
            if (!provider.isEmpty() && !provider.equals(slug) && !b.callName.startsWith(provider + "_")) continue;
            String hint = McpSettings.compactArgHint(b.operation.getSchema());
            tools.put(new JSONObject().put("name", b.callName).put("provider", slug)
                .put("hint", hint));
        }
        return new JSONObject().put("ok", true).put("count", tools.length()).put("tools", tools).toString();
    }

    private static McpSettings.Selected ensureSelected(Context ctx) throws Exception {
        McpSettings.Selected s = McpSettings.selected;
        if (s == null || s.bindings.isEmpty()) {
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