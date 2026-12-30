package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Per-chat coding scope and directory grants.
 *
 * <p>The provider receives the current directory and a grant set for each
 * operation. Only the workspace location is persisted. The provider remains
 * responsible for enforcing the root, symlink, and pattern restrictions.</p>
 */
final class CodingWorkspace {
    static final String PROVIDER = "newtermux";
    static final String SHELL = "exec_shell_command";
    final String root, identity;
    private String cwd;
    private final java.util.List<JSONObject> grants = new java.util.ArrayList<>();
    private final java.util.Map<String, Boolean> decisions = new java.util.LinkedHashMap<>();

    private CodingWorkspace(JSONObject data) throws JSONException {
        root = data.getString("workspace_root");
        identity = data.getString("identity");
        cwd = data.getString("cwd");
        if (!PROVIDER.equals(data.getString("provider")) || !root.startsWith("/") || !contains(cwd))
            throw new JSONException("Invalid workspace location");
    }

    private boolean contains(String path) {
        return (root.equals(path) || path.startsWith(root.equals("/") ? "/" : root + "/"))
                && !("/" + path + "/").contains("/../") && !path.contains("\n") && !path.contains("\r");
    }

    static CodingWorkspace restore(JSONObject data) {
        if (data == null) return null;
        try { return new CodingWorkspace(data); }
        catch (JSONException invalid) { return null; }
    }

    JSONObject location() throws JSONException {
        return new JSONObject().put("provider", PROVIDER).put("workspace_root", root)
                .put("identity", identity).put("cwd", cwd);
    }

    String cwd() { return cwd; }

    void accept(String operation, JSONObject result) throws JSONException {
        if (!"set_working_directory".equals(operation) || !result.optBoolean("ok")) return;
        String next = result.getString("cwd");
        if (!contains(next)) throw new JSONException("Invalid directory returned by provider");
        cwd = next;
    }

    static boolean grantable(String name) {
        return !SHELL.equals(name) && !"get_info".equals(name);
    }

    static boolean treeOperation(String name) {
        return "directory_tree".equals(name) || "file_glob_search".equals(name)
                || "grep_search".equals(name) || "set_working_directory".equals(name)
                || "create_directory".equals(name);
    }

    static void validatePattern(String pattern) {
        if (pattern.isEmpty() || pattern.startsWith("/") || pattern.contains("\\")
                || pattern.contains("//") || pattern.endsWith("/") || pattern.contains("\n")
                || ("/" + pattern + "/").contains("/../") || ("/" + pattern + "/").contains("/./"))
            throw new IllegalArgumentException("Enter a relative file pattern such as src/**/*.kt");
    }

    void grant(String name, JSONObject directory, String pattern) throws JSONException {
        validatePattern(pattern);
        if (!grantable(name) || !contains(directory.getString("directory"))
                || (treeOperation(name) && !"**".equals(pattern)))
            throw new IllegalArgumentException("Unsupported grant");
        grants.add(new JSONObject().put("operation", name).put("directory", directory.getString("directory"))
                .put("identity", directory.getString("identity")).put("pattern", pattern));
    }

    JSONArray rules(String name) {
        JSONArray matches = new JSONArray();
        for (JSONObject rule : grants) if (name.equals(rule.optString("operation"))) matches.put(rule);
        return matches;
    }

    // Session decisions deliberately stay out of location(), saved chats and imports.
    void remember(String name, boolean allow) { decisions.put(name, allow); }
    Boolean decision(String name) { return decisions.get(name); }

    String[] permissions() {
        String[] labels = new String[grants.size() + decisions.size()];
        for (int i = 0; i < labels.length; ++i) {
            JSONObject grant = grants.get(i);
            labels[i] = grant.optString("operation") + "\n" + grant.optString("directory") + "/"
                    + grant.optString("pattern");
        }
        int index = grants.size();
        for (String name : decisions.keySet())
            labels[index++] = (decisions.get(name) ? "Always allow " : "Always deny ") + name + " in this chat";
        return labels;
    }

    void revoke(int index) {
        if (index < grants.size()) grants.remove(index);
        else decisions.remove(new java.util.ArrayList<>(decisions.keySet()).get(index - grants.size()));
    }

    // Android's JSONObject.quote escapes slash characters, which makes pasted paths unusable.
    static String quotePath(String path) { return JSONObject.quote(path).replace("\\/", "/"); }

    String instructions() {
        return "\n\n### Coding environment\nNewTermux project " + quotePath(root)
                + "\nWorking directory " + quotePath(cwd)
                + "\nUse relative paths. Inspect files before editing and verify changes. "
                + "Only set_working_directory changes the chat directory. Shell cwd is temporary.";
    }

    JSONArray forRequest(JSONArray history, String tools) throws JSONException {
        JSONArray request = new JSONArray();
        JSONObject first = history.optJSONObject(0);
        boolean system = first != null && "system".equals(first.optString("role"));
        JSONObject copy = system ? new JSONObject(first.toString()) : new JSONObject().put("role", "system");
        request.put(copy.put("content", copy.optString("content") + instructions() + tools));
        for (int i = system ? 1 : 0; i < history.length(); i++) request.put(history.get(i));
        return request;
    }
}
