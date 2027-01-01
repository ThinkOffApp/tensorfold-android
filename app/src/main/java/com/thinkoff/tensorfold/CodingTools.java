package com.thinkoff.tensorfold;

import android.content.Context;
import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;

/** Overlay on the registered built-in provider, never published to other chats or Connect. */
final class CodingTools {
    private CodingTools() {}

    static McpSettings.Selected attach(Context context, McpSettings.Selected base, JSONArray catalog) throws Exception {
        if (base == null) return null;
        McpSettings.Binding owner = null;
        for (McpSettings.Binding b : base.bindings) {
            if ("localfrontier".equals(b.serverName) && McpConfig.BUILTIN_SPEC.equals(b.link.getUrl())) {
                owner = b;
                break;
            }
        }
        if (owner == null) return base;
        McpSettings.Selected out = new McpSettings.Selected();
        out.bindings.addAll(base.bindings);
        out.errors.putAll(base.errors);
        out.namesComplete = base.namesComplete;
        out.byFile.putAll(base.byFile);
        ArrayList<Remote.Operation> operations = new ArrayList<>();
        for (int i = 0; i < catalog.length(); ++i) {
            JSONObject tool = catalog.getJSONObject(i);
            String name = tool.getString("name");
            if (McpSettings.isToolDenied(context, McpConfig.BUILTIN_SPEC, name)) continue;
            McpSettings.Binding b = new McpSettings.Binding();
            b.link = owner.link;
            b.source = owner.source;
            b.serverName = owner.serverName;
            b.projectName = owner.projectName;
            b.callName = b.serverName + "__" + name;
            if (McpSettings.resolveBinding(out, b.callName) != null)
                throw new IllegalStateException("Duplicate project tool " + name);
            b.coding = true;
            b.operation = new Remote.Operation(name, tool.getString("description"),
                    tool.getJSONObject("parameters").toString());
            operations.add(b.operation);
            out.bindings.add(b);
        }
        if (operations.isEmpty()) return base;
        for (McpSettings.ProviderInfo p : base.providers) {
            if (!owner.serverName.equals(p.namespace)) {
                out.providers.add(p);
                continue;
            }
            McpSettings.ProviderInfo copy = new McpSettings.ProviderInfo();
            copy.name = p.name;
            copy.namespace = p.namespace;
            copy.active = p.active;
            copy.contacted = p.contacted;
            copy.description = p.description;
            copy.toolCount = McpSettings.rememberToolNames(context, p.name, operations);
            out.providers.add(copy);
            out.byFile.put(owner.source, copy);
        }
        return out;
    }

    static String registry(McpSettings.Selected suite) {
        if (suite == null) return "";
        StringBuilder rows = new StringBuilder();
        String[] names = {"list_tool_providers", "list_tools", "search_tools", "register_tool_provider",
                "update_tool_provider", "enable_tool_provider", "disable_tool_provider", "unregister_tool_provider"};
        for (String name : names) {
            McpSettings.Binding b = McpSettings.discoveryBinding(suite, name);
            if (b == null && name.equals("list_tool_providers"))
                b = McpSettings.discoveryBinding(suite, "list_servers");
            if (b == null || !McpConfig.isInProcess(b.link.getUrl())) continue;
            try {
                JSONObject schema = new JSONObject(b.operation.getSchema());
                JSONObject props = schema.optJSONObject("properties");
                JSONArray required = schema.optJSONArray("required");
                java.util.Set<String> mandatory = new java.util.HashSet<>();
                if (required != null) for (int i = 0; i < required.length(); i++) mandatory.add(required.getString(i));
                java.util.List<String> args = new ArrayList<>();
                if (props != null) for (java.util.Iterator<String> keys = props.keys(); keys.hasNext();) {
                    String key = keys.next();
                    args.add(key + (mandatory.contains(key) ? "" : "?"));
                }
                rows.append('|').append(b.operation.getName()).append('|')
                        .append(String.join(", ", args)).append("|\n");
            } catch (org.json.JSONException e) {
                throw new IllegalStateException("Invalid registry schema for " + name, e);
            }
        }
        if (rows.length() == 0) return "";
        return "\n## Demand-loaded tool registry\n\nDiscover tools and manage providers through the tool registry. "
                + "Prefix each name with `localfrontier__` when calling these tools:\n\n"
                + "|Name|Arguments|\n|---|---|\n" + rows
                + "\n`?` optional. Filters support case-insensitive globs (`*`, `?`, `|`). Provider changes require approval.\n";
    }

    static String names(McpSettings.Selected suite) {
        if (suite == null) return "";
        java.util.List<String> names = new ArrayList<>();
        for (McpSettings.Binding b : suite.bindings) if (b.coding) names.add(b.operation.getName());
        if (names.isEmpty()) return "";
        return "\n\nStandard coding tools (prefix each call with `localfrontier__`):\n"
                + String.join(", ", names)
                + (McpSettings.discoveryBinding(suite, "search_tools") == null ? ""
                    : "\nUse `search_tools` to resolve unfamiliar calling conventions.")
                + "\nChoose the tool that produces the most accurate and complete result. "
                + "If several tools do that equally well, prefer the simplest solution. "
                + "Break ties in favor of standard coding tools.";
    }

    static String discover(McpSettings.Selected suite, String name, String args) throws Exception {
        switch (name) {
            case "list_tool_providers": case "list_servers": return McpSuiteBridge.listServersIn(suite, args);
            case "list_tools": return McpSuiteBridge.listToolsIn(suite, args);
            case "search_tools": return McpSuiteBridge.searchToolsIn(suite, args);
            default: throw new IllegalArgumentException("Unknown discovery operation");
        }
    }
}
