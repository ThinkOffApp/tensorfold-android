package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Fits a chat into the engine's prompt: the system message, then the newest whole turns (a turn starts at a user
 * message) whose estimated size fits the budget. Tokens are estimated from characters, on the safe side: a third
 * of the characters plus a few for each message's chat-template marks.
 */
final class ChatContext {
    private ChatContext() {}

    static int estimate(JSONObject m) {
        int chars = m.optString("content").length();
        JSONArray calls = m.optJSONArray("tool_calls");
        if (calls != null) chars += calls.toString().length();
        return chars / 3 + 8;
    }

    /** The chat itself when it fits; otherwise a copy with the oldest turns left out (never the last one). */
    static JSONArray fit(JSONArray history, int budget) {
        int total = 0;
        for (int i = 0; i < history.length(); i++) total += estimate(history.optJSONObject(i));
        if (total <= budget) return history;

        int first = 0;
        JSONObject sys = history.optJSONObject(0);
        boolean hasSystem = sys != null && "system".equals(sys.optString("role"));
        int used = hasSystem ? estimate(sys) : 0;
        if (hasSystem) first = 1;
        int start = history.length();
        int run = 0;
        for (int i = history.length() - 1; i >= first; i--) {
            JSONObject m = history.optJSONObject(i);
            run += estimate(m);
            if ("user".equals(m.optString("role"))) {
                if (used + run > budget && start < history.length()) break;
                used += run;
                run = 0;
                start = i;
            }
        }
        JSONArray out = new JSONArray();
        if (hasSystem) out.put(sys);
        for (int i = start; i < history.length(); i++) out.put(history.optJSONObject(i));
        return out;
    }
}
