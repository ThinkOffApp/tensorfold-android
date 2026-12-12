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
        String text = m.optString("content");
        JSONArray calls = m.optJSONArray("tool_calls");
        if (calls != null) text += calls.toString();
        return tokens(text) + 8;
    }

    /**
     * Estimated tokens: a third of a token per Latin character, but a whole one per CJK, kana, hangul or other wide
     * script character and per emoji, which the tokenizer rarely merges. An estimate, not a count: the engine's own
     * limit still stands, and two failures in a row start the chat fresh (ChatActivity).
     */
    static int tokens(String s) {
        int narrow = 0, wide = 0;
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            i += Character.charCount(c);
            if (c < 0x0250 || (c >= 0x2000 && c < 0x2E80)) narrow++;
            else wide++;
        }
        return (narrow + 2) / 3 + wide;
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
