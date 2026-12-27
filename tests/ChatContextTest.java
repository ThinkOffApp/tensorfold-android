package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONObject;

/** A long chat keeps its system message and newest whole turns; a short one is sent as it is. */
public final class ChatContextTest {
    private static void check(boolean value, String what) {
        if (!value) throw new AssertionError(what);
    }
    private static JSONObject m(String role, String text) throws Exception {
        return new JSONObject().put("role", role).put("content", text);
    }
    public static void main(String[] args) throws Exception {
        JSONArray h = new JSONArray().put(m("system", "Be brief."));
        for (int i = 0; i < 20; i++) {
            h.put(m("user", "question " + i + " " + "x".repeat(300)));
            h.put(m("assistant", "answer " + i + " " + "y".repeat(300)));
        }
        h.put(m("user", "last question"));
        JSONArray s = ChatContext.fit(h, 1000);
        check(s.length() < h.length(), "not trimmed");
        check("system".equals(s.getJSONObject(0).getString("role")), "system kept");
        check("user".equals(s.getJSONObject(1).getString("role")), "starts at a user turn");
        check(s.getJSONObject(s.length() - 1).getString("content").equals("last question"), "last kept");
        int total = 0;
        for (int i = 0; i < s.length(); i++) total += ChatContext.estimate(s.getJSONObject(i));
        check(total <= 1000, "over budget " + total);

        JSONArray small = new JSONArray().put(m("system", "a")).put(m("user", "hi"));
        check(ChatContext.fit(small, 1000) == small, "short chat changed");
        JSONArray thinking = ChatContext.request(small, null, true);
        JSONArray thinkingOff = ChatContext.withThinking(thinking, false);
        check(thinking.getJSONObject(0).getBoolean("enable_thinking"), "thinking request enabled");
        check(!thinkingOff.getJSONObject(0).getBoolean("enable_thinking"), "recovery overrides thinking off");
        check(!small.getJSONObject(0).has("enable_thinking"), "per-turn option does not mutate history");

        JSONArray huge = new JSONArray().put(m("system", "a")).put(m("user", "z".repeat(9000)));
        check(ChatContext.fit(huge, 1000).length() == 2, "last turn dropped");
        check(ChatContext.tokens("日本語のテキスト") == 8, "CJK counts one each");
        check(ChatContext.tokens("hello world!") == 4, "Latin a third each");
        // A trimmed chat keeps its start while the next turns still fit, so the engine reuses what it read.
        int from = ChatContext.keepFrom(h, 1000, 0);
        check(from > 1 && "user".equals(h.getJSONObject(from).getString("role")), "trimmed start at a user turn");
        int tok = 0;
        JSONArray kept = ChatContext.from(h, from);
        for (int i = 0; i < kept.length(); i++) tok += ChatContext.estimate(kept.getJSONObject(i));
        check(tok <= 600 + 120, "new start leaves room: " + tok);
        JSONArray grown = new JSONArray(h.toString());
        grown.put(m("assistant", "short answer"));
        grown.put(m("user", "next question"));
        check(ChatContext.keepFrom(grown, 1000, from) == from, "start moved while the chat still fits");
        JSONArray grownMore = new JSONArray(grown.toString());
        for (int i = 0; i < 6; i++) { grownMore.put(m("assistant", "a".repeat(300))); grownMore.put(m("user", "q".repeat(300))); }
        int later = ChatContext.keepFrom(grownMore, 1000, from);
        check(later > from, "start stays although the chat no longer fits");
        tok = 0;
        kept = ChatContext.from(grownMore, later);
        for (int i = 0; i < kept.length(); i++) tok += ChatContext.estimate(kept.getJSONObject(i));
        check(tok <= 1000, "over budget after a move " + tok);
        check(ChatContext.keepFrom(small, 1000, 0) == 1 && ChatContext.from(small, 1) == small, "short chat untrimmed");
        check(ChatContext.keepFrom(huge, 1000, 0) == 1, "a huge last turn is still sent");
        System.out.println("ChatContextTest ok");
    }
}
