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

        JSONArray huge = new JSONArray().put(m("system", "a")).put(m("user", "z".repeat(9000)));
        check(ChatContext.fit(huge, 1000).length() == 2, "last turn dropped");
        check(ChatContext.tokens("日本語のテキスト") == 8, "CJK counts one each");
        check(ChatContext.tokens("hello world!") == 4, "Latin a third each");
        System.out.println("ChatContextTest ok");
    }
}
