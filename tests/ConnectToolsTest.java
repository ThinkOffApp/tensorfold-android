package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.HashSet;
import java.util.Set;

/** Host-side checks using Android's org.json implementation. No phone, key or model. */
public final class ConnectToolsTest {
    private static void check(boolean value, String label) {
        if (!value) throw new AssertionError(label);
    }

    private static JSONObject message(String role) throws Exception {
        return new JSONObject().put("role", role).put("content", "");
    }

    public static void main(String[] args) throws Exception {
        JSONObject body = new JSONObject("""
                {"tools":[{"type":"function","function":{"name":"find-2","description":"Find a file",
                 "parameters":{"type":"object","properties":{"path":{"type":"string"},"limit":{"type":"integer"}},
                 "required":["path"]}}}]}""");
        ConnectTools tools = new ConnectTools(body);
        JSONArray h = new JSONArray().put(message("user").put("content", "find it"));
        JSONArray prepared = tools.prepare(h, 1728);
        check(prepared.length() == 2 && prepared.getJSONObject(0).getString("content").contains("Find a file"),
                "tool description reaches the system message");
        check(!tools.required && tools.enabled(), "auto");
        String block = "<function=find-2>\n<parameter=path>\na \"file\"\n</parameter>\n"
                + "<parameter=limit>2</parameter>\n</function>";
        JSONObject call = tools.parse("<tool_call>\n" + block + "\n</tool_call>");
        check(call != null && tools.parse(block) != null, "with and without special tokens");
        String id = call.getString("id");
        JSONObject delta = new JSONObject(ConnectTools.assistantCall(tools.parse(block), true));
        check(delta.isNull("content") && delta.getJSONArray("tool_calls").getJSONObject(0).getInt("index") == 0,
                "streaming call index");
        JSONObject wire = new JSONObject(ConnectTools.assistantCall(call, false));
        check(wire.getString("role").equals("assistant") && wire.isNull("content")
                && !wire.getJSONArray("tool_calls").getJSONObject(0).has("index"), "non-streamed call");
        check(!id.equals(tools.parse(block).getString("id")), "fresh ids");
        JSONObject fn = call.getJSONObject("function");
        check(fn.get("arguments") instanceof String, "wire arguments");
        JSONObject parsed = new JSONObject(fn.getString("arguments"));
        check(parsed.get("limit") instanceof Number && parsed.getString("path").equals("a \"file\""), "types");
        for (String invalid : new String[] {"Example: " + block, "```\n" + block + "\n```", block + block,
                block.replace("find-2", "other"), block.replace("path", "unknown"), block.replace("limit", "path"),
                block.replace(">2<", ">two<"), block.replace("</function>", ""), "<function=find-2></function>"})
            check(tools.parse(invalid) == null, "not executable: " + invalid);

        Set<String> pending = new HashSet<>();
        JSONObject assistant = message("assistant");
        try {
            tools.prepare(new JSONArray().put(message("user").put("content", "y".repeat(2000))), 300);
            throw new AssertionError("oversized turn accepted");
        } catch (IllegalArgumentException expected) {}
        ConnectTools.history(message("assistant").put("tool_calls", new JSONArray().put(call)), assistant, pending);
        check(assistant.getJSONArray("tool_calls").getJSONObject(0).getJSONObject("function")
                .getJSONObject("arguments").getInt("limit") == 2, "template arguments");
        check(pending.contains(id), "pending");
        try {
            ConnectTools.history(message("tool").put("tool_call_id", "wrong"), message("tool"), pending);
            throw new AssertionError("unmatched result accepted");
        } catch (IllegalArgumentException expected) {}
        JSONObject result = message("tool").put("content", "ok");
        ConnectTools.history(message("tool").put("tool_call_id", id), result, pending);
        check(pending.isEmpty() && result.getString("tool_call_id").equals(id), "result linked");
        try {
            ConnectTools.history(message("tool").put("tool_call_id", id), result, pending);
            throw new AssertionError("replayed result accepted");
        } catch (IllegalArgumentException expected) {}
        check(!new ConnectTools(body.put("tool_choice", "none")).enabled(), "disabled");
        check(new ConnectTools(body.put("tool_choice", "required")).required, "required");
        JSONObject named = new JSONObject().put("type", "function").put("function", new JSONObject().put("name", "find-2"));
        check(new ConnectTools(body.put("tool_choice", named)).required, "named");
        named.getJSONObject("function").put("name", "other");
        try {
            new ConnectTools(body);
            throw new AssertionError("undeclared named choice accepted");
        } catch (IllegalArgumentException expected) {}
        System.out.println("ConnectToolsTest ok");
    }
}
