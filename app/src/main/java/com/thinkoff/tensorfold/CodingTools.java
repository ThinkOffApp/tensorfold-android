package com.thinkoff.tensorfold;

import android.content.Context;
import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;

/** Overlay on the registered built-in provider, never published to other chats or Connect. */
final class CodingTools {
    private CodingTools() {}

    static McpSettings.Selected attach(Context context, McpSettings.Selected base, JSONArray catalog,
                                       boolean coder) throws Exception {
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
            b.eager = coder && tool.getBoolean("eager");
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

    static String discover(McpSettings.Selected suite, String name, String args) throws Exception {
        switch (name) {
            case "list_tool_providers": case "list_servers": return McpSuiteBridge.listServersIn(suite, args);
            case "list_tools": return McpSuiteBridge.listToolsIn(suite, args);
            case "search_tools": return McpSuiteBridge.searchToolsIn(suite, args);
            default: throw new IllegalArgumentException("Unknown discovery operation");
        }
    }
}
