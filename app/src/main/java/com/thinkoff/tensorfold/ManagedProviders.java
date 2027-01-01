package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.SharedPreferences;
import java.net.URI;
import java.util.*;
import org.json.*;

/** Operator-reviewed HTTP providers. Chat overlays never enter the shared MCP snapshot. */
final class ManagedProviders {
    static final String ARCHIVE = "chat_providers";
    static boolean manages(McpSettings.Binding b) {
        return b != null && McpConfig.BUILTIN_SPEC.equals(b.link.getUrl())
                && b.operation.getName().matches("(register|update|enable|disable|unregister)_tool_provider");
    }

    static String name(String value) {
        if (!value.matches("[a-zA-Z0-9]{1,32}")) throw new IllegalArgumentException("Use 1–32 ASCII letters or digits.");
        return McpConfig.validatedName(value);
    }

    static String endpoint(String url) {
        try {
            URI u = new URI(url);
            if (("https".equals(u.getScheme()) || "http".equals(u.getScheme())) && u.getHost()!=null
                    && u.getRawUserInfo()==null && u.getRawQuery()==null && u.getFragment()==null
                    && u.getPort()!=0 && u.getPort()<=65535 && url.length()<=512 && url.equals(u.toASCIIString()))
                return url;
        } catch (Exception ignored) {}
        throw new IllegalArgumentException("Use an HTTP(S) endpoint without credentials, query or fragment.");
    }

    static final class Change {
        final String key, target, before, owner, url, snapshot, action;
        final boolean enabled, remove;
        Change(JSONObject all, String chat, Set<String> taken, String action, JSONObject args) throws Exception {
            this.action = action;
            if (chat==null || chat.isEmpty()) throw new IllegalArgumentException("Missing chat");
            snapshot = all.toString();
            key = name(args.getString("name"));
            JSONObject old = all.optJSONObject(key);
            boolean create = action.equals("register_tool_provider");
            boolean update = action.equals("update_tool_provider");
            remove = action.equals("unregister_tool_provider");
            if (create && old!=null) throw new IllegalArgumentException("Provider name in use.");
            if (!create && (old==null || !visible(old, chat))) throw new IllegalArgumentException("Unknown managed provider.");
            before = old==null ? "" : describe(key, old);
            target = update && args.has("new_name") ? name(args.getString("new_name")) : key;
            if (taken.contains(target) || (!target.equals(key) && all.has(target)))
                throw new IllegalArgumentException("Provider name in use or reserved.");
            String scope = args.has("scope") ? args.getString("scope") :
                    old!=null && old.getString("owner").isEmpty() ? "persistent" : "chat";
            if (!scope.equals("chat") && !scope.equals("persistent")) throw new IllegalArgumentException("Invalid scope.");
            owner = scope.equals("chat") ? chat : "";
            url = endpoint(args.has("url") ? args.getString("url") : old == null ? "" : old.getString("url"));
            if (args.has("enabled") && !(args.get("enabled") instanceof Boolean)) throw new IllegalArgumentException("Expected boolean enabled.");
            enabled = action.equals("enable_tool_provider") || ((create || update) &&
                    args.optBoolean("enabled", old != null && old.optBoolean("enabled")));
        }
        String review() throws Exception {
            return (before.isEmpty() ? "" : "Current\n"+before+"\n\n") + (remove ? "Remove this registration." :
                    "Proposed\n"+describe(target, record(enabled))+(enabled ? "\nConnect now and list tools." : "\nSave without connecting."));
        }
        JSONObject record(boolean active) throws Exception {
            return new JSONObject().put("owner",owner).put("url",url).put("enabled",active);
        }
    }

    static String describe(String name, JSONObject item) throws Exception {
        return name+" · "+(item.getString("owner").isEmpty()?"All chats":"This chat")+" · "+
                (item.getBoolean("enabled")?"Enabled":"Disabled")+"\n"+item.getString("url");
    }
    private static boolean visible(JSONObject item,String chat) throws Exception {
        String owner=item.getString("owner");
        return owner.isEmpty() || owner.equals(chat);
    }
    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("managed_providers",0);
    }
    static JSONObject read(Context context) throws Exception {
        return new JSONObject(prefs(context).getString("entries","{}"));
    }
    static Set<String> reserved(McpSettings.Selected base) {
        Set<String> names=new HashSet<>(Arrays.asList("localfrontier","newtermux","termux","adbmcp","socket","zword"));
        if(base!=null) for(McpSettings.ProviderInfo p:base.providers) names.add(p.namespace.toLowerCase(Locale.ROOT));
        return names;
    }

    /** Called on a worker only after the operator has reviewed this exact change. */
    static synchronized String apply(Context context, Change c) throws Exception {
        JSONObject all=read(context);
        if(!all.toString().equals(c.snapshot) || reserved(McpSettings.selected).contains(c.target)
                || new McpSettings(context).storedNameInUse(c.target,null))
            throw new IllegalStateException("Catalog changed. Review again.");
        JSONObject item=c.record(false);
        String error=null;
        if(c.enabled) try {
            JSONArray catalog=new JSONArray();
            Set<String> names=new HashSet<>();
            for(Remote.Operation op:new Remote(c.url,"").list()){
                if(!op.getName().matches("[A-Za-z0-9_.-]{1,200}") || !names.add(op.getName()))
                    throw new IllegalArgumentException("Invalid tool name");
                catalog.put(new JSONArray().put(op.getName()).put(op.getDescription()).put(op.getSchema()));
            }
            item.put("catalog",catalog).put("enabled",true);
        } catch(Exception e){ error="Connection or catalog check failed. Saved disabled. Retry enable_tool_provider."; }
        all.remove(c.key);
        if(!c.remove) all.put(c.target,item);
        if(!prefs(context).edit().putString("entries",all.toString()).commit()) throw new java.io.IOException();
        return new JSONObject().put("name",c.target).put("registered",!c.remove)
                .put("enabled",item.getBoolean("enabled")).put("error",error).toString();
    }

    static synchronized void forget(Context ctx,String chat) throws Exception {
        JSONObject all=read(ctx);
        for(Iterator<String> i=all.keys();i.hasNext();)
            if(chat.equals(all.getJSONObject(i.next()).getString("owner"))) i.remove();
        if(!prefs(ctx).edit().putString("entries",all.toString()).commit()) throw new java.io.IOException();
    }

    static JSONArray exportChat(Context ctx,String chat) throws Exception {
        JSONObject all=read(ctx);
        JSONArray rows=new JSONArray();
        for(Iterator<String> i=all.keys();i.hasNext();){
            String key=i.next();
            JSONObject item=all.getJSONObject(key);
            if(chat.equals(item.getString("owner"))) rows.put(new JSONObject().put("name",key).put("url",item.getString("url")));
        }
        return rows;
    }

    static McpSettings.Selected attach(Context ctx,String chat,McpSettings.Selected base) throws Exception {
        if(base==null || base.bindings.isEmpty()) return base;
        JSONObject all=read(ctx);
        if(all.length()==0)return base;
        McpSettings.Selected out=new McpSettings.Selected();
        out.providers.addAll(base.providers);
        out.bindings.addAll(base.bindings);
        out.byFile.putAll(base.byFile);
        out.errors.putAll(base.errors);
        out.namesComplete=base.namesComplete;
        Set<String> taken=reserved(base);
        for(Iterator<String> i=all.keys();i.hasNext();){
            String key=i.next();
            JSONObject item=all.getJSONObject(key);
            if(!visible(item,chat) || taken.contains(key))continue;
            McpSettings.ProviderInfo p=new McpSettings.ProviderInfo();
            p.namespace=p.name=key;
            p.description=item.getString("owner").isEmpty()?"All chats":"This chat";
            p.active=item.getBoolean("enabled");
            out.providers.add(p);
            if(!p.active)continue;
            Remote remote=new Remote(item.getString("url"),"");
            JSONArray catalog=item.getJSONArray("catalog");
            p.toolCount=catalog.length();
            p.contacted=true;
            for(int k=0;k<catalog.length();k++){
                JSONArray row=catalog.getJSONArray(k);
                if(McpSettings.isToolDenied(ctx,remote.getUrl(),row.getString(0)))continue;
                McpSettings.Binding b=new McpSettings.Binding();
                b.serverName=b.projectName=key;
                b.link=remote;
                b.operation=new Remote.Operation(row.getString(0),row.getString(1),row.getString(2));
                b.callName=key+"__"+b.operation.getName();
                out.bindings.add(b);
            }
        }
        return out;
    }
}
