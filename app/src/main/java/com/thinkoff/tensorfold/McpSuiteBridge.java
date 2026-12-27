package com.thinkoff.tensorfold;

import android.content.Context;
import org.json.JSONArray;
import org.json.JSONObject;

/** Answers {@code local_mcp} discovery tools against the live {@link McpSettings.Selected} suite. */
final class McpSuiteBridge {
    private McpSuiteBridge() {}

    static String listServers(Context ctx) throws Exception {
        return listServers(ctx, "{}");
    }

    static String listServers(Context ctx, String argsJson) throws Exception {
        return listServersIn(refreshSelected(ctx), argsJson);
    }

    static String listServersIn(McpSettings.Selected s, String argsJson) throws Exception {
        JSONObject args = argsJson == null || argsJson.isEmpty() ? new JSONObject() : new JSONObject(argsJson);
        String filter = args.optString("name", "").trim();
        JSONObject result = new JSONObject();
        JSONArray servers = new JSONArray();
        for (McpSettings.ProviderInfo provider : s.providers) {
            if (!filter.isEmpty() && !matchesProviderName(filter, provider.namespace, provider.name)) continue;
            servers.put(new JSONObject().put("name", provider.name)
                    .put("namespace_prefix", provider.namespace + "__")
                    .put("description", provider.description)
                    .put("enabled", provider.active)
                    .put("tool_count", provider.toolCount == null ? JSONObject.NULL : provider.toolCount));
        }
        result.put("servers", servers);
        return report(s, result);
    }

    static String listTools(Context ctx, String argsJson) throws Exception {
        return listToolsIn(refreshSelected(ctx), argsJson);
    }

    static String listToolsIn(McpSettings.Selected s, String argsJson) throws Exception {
        JSONObject args = argsJson == null || argsJson.isEmpty() ? new JSONObject() : new JSONObject(argsJson);
        String filter = args.optString("name", "").trim();
        JSONObject result = new JSONObject();
        JSONArray tools = new JSONArray();
        for (McpSettings.Binding b : s.bindings) {
            if (!filter.isEmpty() && !matchesProviderName(filter, b.serverName, b.projectName)) continue;
            tools.put(toolJson(s, b));
        }
        result.put("tools", tools);
        return report(s, result);
    }

    static String searchTools(Context ctx, String argsJson) throws Exception {
        return searchToolsIn(refreshSelected(ctx), argsJson);
    }

    static String searchToolsIn(McpSettings.Selected s, String argsJson) throws Exception {
        JSONObject args = argsJson == null || argsJson.isEmpty() ? new JSONObject() : new JSONObject(argsJson);
        String name = args.optString("name", "").trim();
        String description = args.optString("description", "").trim();
        name = normalizeToolPattern(name);
        JSONArray tools = new JSONArray();
        for (McpSettings.Binding b : s.bindings) {
            if (!name.isEmpty() && !glob(name, b.callName) && !glob(name, b.operation.getName())
                    && !glob(name, b.serverName) && !glob(name, b.serverName + "__")
                    && !glob(name, b.projectName)) continue;
            if (!description.isEmpty() && !glob(description, b.operation.getDescription())) continue;
            tools.put(toolJson(s, b));
        }
        return report(s, new JSONObject(ToolDiscovery.searchResult(tools, args)));
    }

    private static JSONObject toolJson(McpSettings.Selected s, McpSettings.Binding b) throws Exception {
        int uses = 0;
        for (McpSettings.Binding x : s.bindings) if (x.operation.getName().equals(b.operation.getName())) uses++;
        JSONObject tool = new JSONObject().put("full_name", b.callName)
                .put("bare_name", s.namesComplete && uses == 1 ? b.operation.getName() : JSONObject.NULL)
                .put("provider_name", b.projectName)
                .put("namespace_prefix", b.serverName + "__")
                .put("description", b.operation.getDescription())
                .put("input_schema", new JSONObject(b.operation.getSchema()));
        return tool;
    }

    private static boolean matchesProviderName(String filter, String namespace, String providerName) {
        String pattern = normalizeToolPattern(filter);
        return glob(pattern, namespace) || glob(pattern, namespace + "__") || glob(pattern, providerName);
    }

    private static String normalizeToolPattern(String pattern) {
        String value = pattern == null ? "" : pattern.trim();
        // A suffix-only qualified search such as "__read_file" means any provider's read_file.
        return value.startsWith("__") ? "*" + value : value;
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
        if (s == null || s.bindings.isEmpty()) throw new IllegalStateException("No MCP discovery tools are currently available");
        return s;
    }

    private static String report(McpSettings.Selected suite, JSONObject result) throws Exception {
        if (!suite.namesComplete) {
            result.put("incomplete", true);
            result.put("errors", new JSONObject(suite.errors));
        }
        return result.toString();
    }
}
