package com.thinkoff.tensorfold;

import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** A user question may require discovery, edits and verification before a final answer. */
final class McpToolChain {
    static final int CHAT_LIMIT = 2;
    static final int CODER_LIMIT = 12;

    private McpToolChain() {}

    /** Count completed calls only. A test can run again after an edit, or in a new user turn. */
    static String stopReason(JSONArray history, String fullName, Map<String, String> args, int limit) {
        return stopReason(history, fullName, new JSONObject(args), limit);
    }

    static String stopReason(JSONArray history, String fullName, JSONObject args, int limit) {
        int calls = 0;
        for (int i = history.length() - 1; i >= 0; i--) {
            JSONObject message = history.optJSONObject(i);
            if (message == null || "user".equals(message.optString("role"))) break;
            JSONArray recorded = message.optJSONArray("tool_calls");
            if (recorded == null || recorded.length() == 0) continue;
            if (calls == 0) {
                JSONObject last = recorded.optJSONObject(recorded.length() - 1);
                JSONObject fn = last == null ? null : last.optJSONObject("function");
                if (fn != null && fullName.equals(fn.optString("name"))
                        && sameArguments(fn.optJSONObject("arguments"), args)) {
                    return "Stopped a repeated call to " + fullName + ". Its previous result is in this chat.";
                }
            }
            calls += recorded.length();
            if (calls >= limit) return "Reached the limit of " + limit + " MCP calls for this request. Send a message to continue.";
        }
        return null;
    }

    private static boolean sameArguments(JSONObject previous, JSONObject args) {
        if (previous == null || previous.length() != args.length()) return false;
        java.util.Iterator<String> keys = args.keys();
        while (keys.hasNext()) {
            String key = keys.next();
            if (!previous.has(key) || !String.valueOf(args.opt(key)).equals(String.valueOf(previous.opt(key))))
                return false;
        }
        return true;
    }

    static JSONObject appendResult(JSONArray history, String fullName, Map<String, String> args,
            String reasoning, String result) throws JSONException {
        return appendResult(history, fullName, new JSONObject(args), reasoning, result);
    }

    static JSONObject appendResult(JSONArray history, String fullName, JSONObject args,
            String reasoning, String result) throws JSONException {
        return appendResult(history, fullName, args, "", reasoning, result);
    }

    static JSONObject appendResult(JSONArray history, String fullName, JSONObject args,
            String content, String reasoning, String result) throws JSONException {
        JSONObject call = new JSONObject().put("type","function").put("function",
                new JSONObject().put("name", fullName).put("arguments", args));
        JSONObject assistant = new JSONObject().put("role", "assistant").put("content", content)
                .put("tool_calls", new JSONArray().put(call));
        if (!reasoning.isEmpty()) assistant.put("reasoning_content", reasoning);
        history.put(assistant);
        history.put(new JSONObject().put("role", "tool").put("content", result));
        return assistant;
    }
}
