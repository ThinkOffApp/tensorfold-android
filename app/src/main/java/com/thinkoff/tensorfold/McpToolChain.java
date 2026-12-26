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

    private static boolean sameArguments(JSONObject previous, Map<String, String> args) {
        if (previous == null || previous.length() != args.size()) return false;
        for (Map.Entry<String, String> arg : args.entrySet()) {
            if (!arg.getValue().equals(previous.optString(arg.getKey(), null))) return false;
        }
        return true;
    }

    static JSONObject appendResult(JSONArray history, String fullName, Map<String, String> args,
            String reasoning, String result) throws JSONException {
        // Canonical names make an alias and its qualified spelling the same operation.
        JSONObject call = new AgentTools.Call(fullName, args).toJson();
        JSONObject assistant = new JSONObject().put("role", "assistant").put("content", "")
                .put("tool_calls", new JSONArray().put(call));
        if (!reasoning.isEmpty()) assistant.put("reasoning_content", reasoning);
        history.put(assistant);
        history.put(new JSONObject().put("role", "tool").put("content", result));
        return assistant;
    }
}
