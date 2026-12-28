package com.thinkoff.tensorfold;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/**
 * Links a visible tool disclosure to its structured conversation records.
 * Grouped calls retain their ordinal, state, and call ID so each row can be
 * expanded independently while the saved history remains one assistant turn.
 */
final class ChatDetails {
    private static final String PREFIX = "MCP · ";
    final String thought, name, result;
    final JSONObject arguments;
    int position = 1, total = 1;
    String state = "done";

    ChatDetails display(int position, int total, String state) {
        this.position = position;
        this.total = total;
        this.state = state;
        return this;
    }

    void saveDisplay(JSONObject bubble) throws JSONException {
        if (total > 1) bubble.put("position", position).put("total", total);
        if (!"done".equals(state)) bubble.put("tool_state", state);
    }

    ChatDetails(String thought, String name, JSONObject arguments, String result) {
        this.thought = thought;
        this.name = name;
        this.arguments = arguments;
        this.result = result;
    }

    String label() {
        int separator = name.indexOf("__");
        return (total > 1 ? position + "/" + total + " · " : PREFIX) + (separator < 0 ? name : name.substring(separator + 2));
    }

    String display(boolean raw) {
        String output = result == null ? "" : result;
        if (raw) return name + "\n" + arguments + "\n" + output;
        return (total > 1 ? name : label()) + "\n\nArguments\n" + pretty(arguments.toString())
                + "\n\nResult\n" + (output.isEmpty() ? "(empty)" : pretty(output));
    }

    static void link(JSONObject bubble, JSONObject assistant) throws JSONException {
        JSONArray calls = assistant.optJSONArray("tool_calls");
        if (calls != null && calls.length() > 0) {
            String callId = calls.getJSONObject(calls.length() - 1).optString("id");
            if (!callId.isEmpty()) {
                bubble.put("message_id", callId);
                return;
            }
        }
        String id = UUID.randomUUID().toString();
        assistant.put("id", id);
        bubble.put("message_id", id);
    }

    private static ChatDetails read(JSONArray history, int index) {
        JSONObject assistant = history.optJSONObject(index);
        if (assistant == null || !"assistant".equals(assistant.optString("role"))) return null;
        String thought = assistant.optString("reasoning_content");
        JSONArray calls = assistant.optJSONArray("tool_calls");
        if (calls == null) return thought.isEmpty() ? null : new ChatDetails(thought, "", null, "");
        JSONObject call = calls.length() == 1 ? calls.optJSONObject(0) : null;
        JSONObject fn = call == null ? null : call.optJSONObject("function");
        JSONObject output = history.optJSONObject(index + 1);
        if (fn == null || fn.optJSONObject("arguments") == null || output == null
                || !"tool".equals(output.optString("role"))) return null;
        return new ChatDetails(thought, fn.optString("name"), fn.optJSONObject("arguments"), output.optString("content"));
    }

    /** A pre-link chat can be restored only when the entire ordered sequence of tool labels agrees. */
    static Map<Integer, ChatDetails> restore(JSONArray history, JSONArray bubbles) {
        Map<String, ChatDetails> byId = new HashMap<>();
        ArrayList<ChatDetails> legacy = new ArrayList<>();
        for (int i = 0; i < history.length(); i++) {
            JSONObject output = history.optJSONObject(i);
            if (output != null && "tool".equals(output.optString("role")) && output.has("tool_call_id")) {
                JSONObject call = McpToolChain.sourceCall(history, i);
                JSONObject fn = call == null ? null : call.optJSONObject("function");
                if (fn != null && fn.optJSONObject("arguments") != null) {
                    JSONObject previous = history.optJSONObject(i - 1);
                    String thought = "assistant".equals(previous.optString("role")) ? previous.optString("reasoning_content") : "";
                    byId.put(call.optString("id"), new ChatDetails(thought, fn.optString("name"),
                            fn.optJSONObject("arguments"), output.optString("content")));
                }
                continue;
            }
            ChatDetails d = read(history, i);
            if (d == null) continue;
            String id = history.optJSONObject(i).optString("id");
            if (!id.isEmpty()) byId.put(id, d);
            else if (d.arguments != null) legacy.add(d);
        }
        Map<Integer, ChatDetails> found = new HashMap<>();
        ArrayList<Integer> labels = new ArrayList<>();
        for (int i = 0; i < bubbles.length(); i++) {
            JSONObject b = bubbles.optJSONObject(i);
            if (b == null || !"assistant".equals(b.optString("role"))) continue;
            ChatDetails d = byId.get(b.optString("message_id"));
            JSONObject attempt = b.optJSONObject("attempt");
            if (attempt != null) d = new ChatDetails(d == null ? "" : d.thought, attempt.optString("name"),
                    attempt.optJSONObject("arguments"), b.optString("text"));
            if (d != null) found.put(i, d.display(b.optInt("position", 1), b.optInt("total", 1),
                    b.optString("tool_state", attempt == null ? "done" : "stopped")));
            else if (!b.has("message_id") && b.optString("text").startsWith(PREFIX)) labels.add(i);
        }
        if (labels.size() != legacy.size()) return found;
        for (int i = 0; i < labels.size(); i++)
            if (!legacy.get(i).label().equals(bubbles.optJSONObject(labels.get(i)).optString("text"))) return found;
        for (int i = 0; i < labels.size(); i++) found.put(labels.get(i), legacy.get(i));
        return found;
    }

    /** Tool output is untrusted plain text, including when it contains markup. */
    static String pretty(String text) {
        try {
            if (text.startsWith("{")) return new JSONObject(text).toString(2);
            if (text.startsWith("[")) return new JSONArray(text).toString(2);
        } catch (JSONException ignored) { }
        return text;
    }
}
