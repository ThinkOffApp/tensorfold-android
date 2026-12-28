package com.thinkoff.tensorfold;

import java.util.Map;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Builds the conversation records for locally executed tool calls.
 *
 * <p>A group has one assistant message with ordered calls and one tool result
 * per call. Results are appended in execution order and are matched by ID when
 * a saved conversation is restored. A later model turn is started only after
 * the group has drained.</p>
 */
final class McpToolChain {
    static final int CHAT_LIMIT = 12;
    static final int CODER_LIMIT = 12;

    private McpToolChain() {}

    /** Counts completed calls in the current user turn and rejects repetition. */
    static String stopReason(JSONArray history, String fullName, Map<String, String> args, int limit) {
        return stopReason(history, fullName, new JSONObject(args), limit);
    }

    static String stopReason(JSONArray history, String fullName, JSONObject args, int limit) {
        int calls = 0;
        for (int i = history.length() - 1; i >= 0; i--) {
            JSONObject message = history.optJSONObject(i);
            if (message == null || ChatContext.startsTurn(message)) break;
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
        return appendResult(history, null, fullName, args, content, reasoning, result);
    }

    /** Appends one result to a still-open group, preserving call and result IDs. */
    static JSONObject appendResult(JSONArray history, JSONObject group, String fullName, JSONObject args,
            String content, String reasoning, String result) throws JSONException {
        String id = "call_" + java.util.UUID.randomUUID().toString().replace("-", "");
        JSONObject call = new JSONObject().put("id", id).put("type","function").put("function",
                new JSONObject().put("name", fullName).put("arguments", args));
        JSONObject output = new JSONObject().put("role", "tool").put("tool_call_id", id).put("content", result);
        if (group == null) {
            group = new JSONObject().put("role", "assistant").put("content", content)
                    .put("tool_calls", new JSONArray());
            if (!reasoning.isEmpty()) group.put("reasoning_content", reasoning);
            history.put(group);
        } else if (history.optJSONObject(history.length() - 1 - group.getJSONArray("tool_calls").length()) != group) {
            throw new JSONException("Tool group is no longer current");
        }
        group.getJSONArray("tool_calls").put(call);
        history.put(output);
        return group;
    }

    /** Finds the assistant call paired with a tool result at {@code resultIndex}. */
    static JSONObject sourceCall(JSONArray history, int resultIndex) {
        int start = resultIndex - 1;
        while (start >= 0) {
            JSONObject previous = history.optJSONObject(start);
            if (previous == null || !"tool".equals(previous.optString("role"))) break;
            start--;
        }
        JSONObject assistant = history.optJSONObject(start);
        if (assistant == null || !"assistant".equals(assistant.optString("role"))) return null;
        JSONArray calls = assistant.optJSONArray("tool_calls");
        JSONObject call = calls == null ? null : calls.optJSONObject(resultIndex - start - 1);
        if (call == null) return null;
        String id = call.optString("id");
        if (id.isEmpty() && calls.length() != 1) return null;
        return id.equals(history.optJSONObject(resultIndex).optString("tool_call_id")) ? call : null;
    }
}
