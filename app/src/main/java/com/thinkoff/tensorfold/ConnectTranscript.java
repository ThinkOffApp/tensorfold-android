package com.thinkoff.tensorfold;

import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;

/** Short, memory-only history of Server mode chat requests. Never retain HTTP headers. */
final class ConnectTranscript {
    private static final ArrayList<ConnectTranscript> recent = new ArrayList<>();
    private static final int LIMIT = 131072;
    final long time = System.currentTimeMillis();
    final String request;
    volatile String response = "Waiting for the model…";

    static synchronized ConnectTranscript begin(JSONObject body) {
        ConnectTranscript entry = new ConnectTranscript(body);
        recent.add(0, entry);
        if (recent.size() > 4) recent.remove(4);
        return entry;
    }

    static synchronized ConnectTranscript get(int index) {
        return index < recent.size() ? recent.get(index) : null;
    }

    static synchronized void clear() { recent.clear(); }

    private static String bounded(String text) {
        if (text.length() <= LIMIT) return text;
        return text.substring(0, LIMIT / 2) + "\n[… middle omitted …]\n" + text.substring(text.length() - LIMIT / 2);
    }

    private ConnectTranscript(JSONObject body) {
        StringBuilder text = new StringBuilder(body.optString("model", "Default model"));
        String effort = body.optString("reasoning_effort", "");
        if (!effort.isEmpty()) text.append(" · ").append(effort);
        JSONArray messages = body.optJSONArray("messages");
        for (int i = 0; messages != null && i < messages.length(); i++) {
            JSONObject msg = messages.optJSONObject(i);
            if (msg != null) append(text, msg);
        }
        if (body.has("tools")) text.append("\n\nTools\n").append(body.opt("tools"));
        request = bounded(text.toString());
    }

    private static void append(StringBuilder text, JSONObject msg) {
        text.append("\n\n").append(msg.optString("role", "assistant"));
        for (String key : new String[]{"name", "tool_call_id", "reasoning_content", "content", "tool_calls", "function_call"}) {
            if (msg.isNull(key) || !msg.has(key)) continue;
            text.append("\n");
            if (!key.equals("content")) text.append(key).append(" · ");
            text.append(msg.opt(key));
        }
    }

    void finish(String message, String reason) {
        StringBuilder text = new StringBuilder("Response · ").append(reason);
        try { append(text, new JSONObject(message)); }
        catch (org.json.JSONException invalid) { text.append("\n").append(message); }
        response = bounded(text.toString());
    }
}
