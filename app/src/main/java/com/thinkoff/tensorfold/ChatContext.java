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

    /** Qwen4 replays its own reasoning through the template, independently of disclosure settings.
     * An absent trace stays absent, including on a turn generated with thinking disabled. */
    static JSONObject assistant(String raw, boolean framed) throws org.json.JSONException {
        JSONObject message = new JSONObject().put("role", "assistant");
        if (!framed) return message.put("content", raw);
        Thoughts.Frame frame = new Thoughts.Frame(raw, true);
        if (!frame.thought.isEmpty()) message.put("reasoning_content", frame.thought);
        return message.put("content", frame.answer);
    }

    /** Options belong to this generation only. Never persist them or edit the chat's first message in place. */
    static JSONArray request(JSONArray messages, JSONArray tools, boolean thinking) throws org.json.JSONException {
        if (messages.length() == 0 || (!thinking && (tools == null || tools.length() == 0))) return messages;
        JSONObject first = new JSONObject(messages.getJSONObject(0).toString());
        if (thinking) first.put("enable_thinking", true);
        if (tools != null && tools.length() > 0) first.put("lab_tools", tools);
        JSONArray out = new JSONArray().put(first);
        for (int i = 1; i < messages.length(); i++) out.put(messages.get(i));
        return out;
    }

    static JSONArray request(JSONArray messages, JSONArray tools, String effort) throws org.json.JSONException {
        JSONArray out = request(messages, tools, !"Off".equals(effort));
        if (out.length() > 0 && ("Low".equals(effort) || "XHigh".equals(effort))) {
            out.getJSONObject(0).put("lab_reasoning_effort", effort.toLowerCase(java.util.Locale.ROOT));
        }
        return out;
    }

    /** Per-turn override applied to a copied request; it never changes the saved system message. */
    static JSONArray withThinking(JSONArray messages, boolean thinking) throws org.json.JSONException {
        if (messages.length() == 0) return messages;
        JSONArray out = new JSONArray();
        JSONObject first = new JSONObject(messages.getJSONObject(0).toString());
        first.put("enable_thinking", thinking);
        if (!thinking) first.remove("lab_reasoning_effort");
        out.put(first);
        for (int i = 1; i < messages.length(); i++) out.put(messages.get(i));
        return out;
    }

    static JSONArray withBudget(JSONArray messages, int budget) throws org.json.JSONException {
        if (messages.length() == 0) return messages;
        JSONObject first = new JSONObject(messages.getJSONObject(0).toString());
        first.put("lab_input_limit", budget);
        JSONArray out = new JSONArray().put(first);
        for (int i = 1; i < messages.length(); i++) out.put(messages.get(i));
        return out;
    }

    /** Opt-in Qwen4 prompt framing; copied onto this request only, never saved in chat history. */
    static JSONArray withThinkNewline(JSONArray messages) throws org.json.JSONException {
        if (messages.length() == 0) return messages;
        JSONArray out = new JSONArray();
        JSONObject first = new JSONObject(messages.getJSONObject(0).toString());
        first.put("lab_think_newline", true);
        out.put(first);
        for (int i = 1; i < messages.length(); i++) out.put(messages.get(i));
        return out;
    }

    // On an exact native count failure, drop only whole older turns. Carry the
    // request options along when the first message itself was a user turn.
    static JSONArray trimOldest(JSONArray messages) throws org.json.JSONException {
        int start = -1;
        for (int i = 0; i < messages.length(); i++) {
            if (!startsTurn(messages.getJSONObject(i))) continue;
            if (start >= 0) {
                JSONArray next = from(messages, i);
                if (next.get(0) != messages.get(0)) {
                    JSONObject first = new JSONObject(next.getJSONObject(0).toString());
                    for (String key : new String[]{"lab_input_limit","enable_thinking","lab_reasoning_effort","lab_tools"})
                        if (messages.getJSONObject(0).has(key)) first.put(key, messages.getJSONObject(0).get(key));
                    next.put(0, first);
                }
                return next;
            }
            start = i;
        }
        return null;
    }

    static boolean startsTurn(JSONObject m) {
        return m != null && "user".equals(m.optString("role")) && !m.optBoolean("lab_continuation")
                && !Musing.ASK_AGAIN.equals(m.optString("content"));
    }

    static JSONObject continuation(String text) throws org.json.JSONException {
        return new JSONObject().put("role", "user").put("content", text).put("lab_continuation", true);
    }

    static int estimate(JSONObject m) {
        String text = m.optString("content");
        if (m.has("reasoning_content")) text += m.optString("reasoning_content");
        JSONArray calls = m.optJSONArray("tool_calls");
        if (calls != null) text += calls.toString();
        JSONArray tools = m.optJSONArray("lab_tools");
        if (tools != null) text += tools.toString();
        return tokens(text) + 8;
    }

    /**
     * Estimated tokens: a third of a token per Latin character, but a whole one per CJK, kana, hangul or other wide
     * script character and per emoji, which the tokenizer rarely merges. An estimate, not a count: the engine's own
     * limit still stands, and the native count is authoritative.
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

    /**
     * Where a trimmed chat starts (the index of its first message after the system message), kept at {@code from}, the
     * last turn's start, while the chat still fits from there. The engine reuses what it read last turn only up to the
     * first message that differs, so a start that moved by one turn each time made it read the whole chat again: 830
     * tokens and 22.6 s before the first word on the Fold8 (21 Dec 2026). A new start leaves room for a few
     * turns (three fifths of the budget), so it moves rarely. {@code from} 0 is no earlier start. The app's own line after
     * a note starts no turn: with a long tool result after it the question itself would be left out.
     */
    static int keepFrom(JSONArray history, int budget, int from) {
        JSONObject sys = history.optJSONObject(0);
        boolean hasSystem = sys != null && "system".equals(sys.optString("role"));
        int first = hasSystem ? 1 : 0;
        int sysTokens = hasSystem ? estimate(sys) : 0;
        int[] tail = new int[history.length() + 1];
        for (int i = history.length() - 1; i >= first; i--) tail[i] = tail[i + 1] + estimate(history.optJSONObject(i));
        if (from <= first && sysTokens + tail[first] <= budget) return first;
        if (from > first && from < history.length() && startsTurn(history.optJSONObject(from))
                && sysTokens + tail[from] <= budget) return from;
        int target = budget * 3 / 5;
        int start = history.length();
        for (int i = history.length() - 1; i >= first; i--) {
            if (!startsTurn(history.optJSONObject(i))) continue;
            if (sysTokens + tail[i] > target && start < history.length()) break;
            start = i;
            if (sysTokens + tail[i] > target) break;
        }
        return start < history.length() ? start : first;
    }

    /** The system message, then the chat from {@code start} on. */
    static JSONArray from(JSONArray history, int start) {
        JSONObject sys = history.optJSONObject(0);
        boolean hasSystem = sys != null && "system".equals(sys.optString("role"));
        if (start <= (hasSystem ? 1 : 0)) return history;
        JSONArray out = new JSONArray();
        if (hasSystem) out.put(sys);
        for (int i = start; i < history.length(); i++) out.put(history.optJSONObject(i));
        return out;
    }

    /**
     * The page a request with Canvas on is about, when it is no longer in what is sent (from {@code start} on), else
     * null. Two pages and their questions do not fit the prompt, so "make it blue" worked and "make it bigger" after it
     * reached the model without any page: with 29 real pages of 1,019 to 2,146 tokens the page was gone at the second
     * change every time, and at the first 9 times (25 Dec 2026). {@code open}: the page on the Canvas,
     * which may be an earlier one of the chat; a drawing there is no page of the chat. Null: the chat's newest page.
     */
    static String lostPage(JSONArray history, int start, String open) {
        int last = history.length() - 1;
        JSONObject request = history.optJSONObject(last);
        if (request == null || !"user".equals(request.optString("role"))) return null;
        for (int i = last - 1; i >= 0; i--) {
            JSONObject m = history.optJSONObject(i);
            if (m == null || !"assistant".equals(m.optString("role"))) continue;
            // The same choice as the Canvas makes: a stopped page or a loose snippet never opened there.
            String page = CanvasCore.pickPage(m.optString("content"));
            if (page == null || (open != null && !open.equals(page))) continue;
            return i >= start ? null : page;
        }
        return null;
    }

    /** Tokens of a page's code: about two for five characters (code splits finer than words). */
    static int codeTokens(String code) {
        return Math.max(tokens(code), code.length() * 2 / 5);
    }

    /**
     * What is sent for a request about a page that fell out: the system message, the newest words after that page as far
     * as they fit, and the request with the page in front. Null when the page would not fit twice, once to read and once
     * to write again: a page cut off half way is worse than an answer without it.
     */
    static JSONArray withPage(JSONArray history, int start, String page, int room) {
        int last = history.length() - 1;
        JSONObject sys = history.optJSONObject(0);
        boolean hasSystem = sys != null && "system".equals(sys.optString("role"));
        String asked = history.optJSONObject(last).optString("content");
        int left = room - (hasSystem ? estimate(sys) : 0) - tokens(CanvasCore.changePrompt("", asked)) - 8 - 2 * codeTokens(page);
        if (left < 0) return null;
        int from = last;
        for (int i = last - 1; i >= Math.max(start, hasSystem ? 1 : 0); i--) {
            JSONObject m = history.optJSONObject(i);
            String text = m.optString("content");
            left -= estimate(m);
            if (left < 0 || text.contains("```") || CanvasCore.pickPage(text) != null) break;   // another page, or a piece of one
            if ("user".equals(m.optString("role"))) from = i;
        }
        JSONArray out = new JSONArray();
        if (hasSystem) out.put(sys);
        for (int i = from; i < last; i++) out.put(history.optJSONObject(i));
        try {
            return out.put(new JSONObject().put("role", "user").put("content", CanvasCore.changePrompt(page, asked)));
        } catch (org.json.JSONException e) {
            return null;
        }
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
            if (startsTurn(m)) {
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
