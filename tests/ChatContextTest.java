package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONObject;
import android.content.SharedPreferences;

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
        JSONArray newline = ChatContext.withThinkNewline(thinking);
        check(newline.getJSONObject(0).getBoolean("lab_think_newline"), "think newline request marker");
        check(!thinking.getJSONObject(0).has("lab_think_newline"), "think newline does not mutate request source");
        SharedPreferences prefs = (SharedPreferences) java.lang.reflect.Proxy.newProxyInstance(
                SharedPreferences.class.getClassLoader(), new Class<?>[]{SharedPreferences.class},
                (proxy, method, args1) -> {
                    if (method.getName().equals("getBoolean") && "coder_qwen4_think_newline".equals(args1[0])) return true;
                    if ((method.getName().equals("getBoolean") || method.getName().equals("getInt") || method.getName().equals("getString")) && args1 != null) return args1[1];
                    throw new UnsupportedOperationException(method.getName());
                });
        check(!ChatOptions.read(prefs, false).qwenThinkNewline, "Chat newline default is off");
        check(ChatOptions.read(prefs, true).qwenThinkNewline, "Coder newline preference is independent");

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
        // Asked again after a note, then a long tool result: the question stays, not only the app's line.
        JSONArray again = new JSONArray(h.toString()).put(m("assistant", "The user is asking about mail.")).put(m("user", Musing.ASK_AGAIN))
                .put(m("assistant", "<tool_call>")).put(m("tool", "r".repeat(2700)));
        check(ChatContext.from(again, ChatContext.keepFrom(again, 1000, from)).getJSONObject(1).getString("content").equals("last question"), "the question is left out");
        // A change to a page that no longer fits: the page goes with the request (25 Dec 2026).
        String page = "<!DOCTYPE html><html><body><canvas></canvas><script>" + "draw();\n".repeat(430) + "</script></body></html>";
        String newer = page.replace("draw", "blue");
        int budget = EngineSetup.promptBudget(EngineSetup.MAX_REPLY), room = EngineSetup.MAX_CTX - 64;
        JSONArray c = new JSONArray().put(m("system", "Pages only.")).put(m("user", "a clock page"))
                .put(m("assistant", "Here it is:\n```html\n" + page + "\n```")).put(m("user", "make it blue"));
        int k = ChatContext.keepFrom(c, budget, 0);
        check(ChatContext.from(c, k).toString().contains("draw();") && ChatContext.lostPage(c, k, page) == null, "one page still fits and is sent once");
        c.put(m("assistant", "```html\n" + newer + "\n```")).put(m("user", "make it bigger"));
        k = ChatContext.keepFrom(c, budget, k);
        check(!ChatContext.from(c, k).toString().contains("blue();"), "two pages do not fit: this test needs longer pages");
        check(newer.equals(ChatContext.lostPage(c, k, newer)) && newer.equals(ChatContext.lostPage(c, k, null)), "the newest page");
        check(page.equals(ChatContext.lostPage(c, k, page)), "an earlier page open on the Canvas wins");
        check(ChatContext.lostPage(c, k, "<html>a drawing</html>") == null, "a drawing on the Canvas is no page of the chat");
        String before = c.toString();
        JSONArray w = ChatContext.withPage(c, k, newer, room);
        check(w.length() == 2 && w.getJSONObject(0).getString("content").equals("Pages only."), "system message and request");
        String r = w.getJSONObject(1).getString("content");
        check(r.contains(newer) && !r.contains("draw();") && r.indexOf("make it bigger") > r.indexOf("</html>"), "the page, then the request");
        check(c.toString().equals(before), "the chat itself is not changed");
        // Words after the page go along (flights found by a search, then "make a page with those flights").
        JSONArray f = new JSONArray(before).put(m("assistant", "Done.")).put(m("user", "find my flights"))
                .put(m("assistant", "AY123 Helsinki to Berlin")).put(m("user", "add those flights"));
        int fk = ChatContext.keepFrom(f, budget, k);
        w = ChatContext.withPage(f, fk, newer, room);
        check(w.toString().contains("AY123") && w.toString().contains("blue();"), "the words after the page are kept");
        check("user".equals(w.getJSONObject(1).getString("role")), "what is kept starts at a user turn");
        // Stopped in its first lines, or a loose snippet after it: the page on the Canvas is still the one before.
        JSONArray h2 = new JSONArray(before).put(m("assistant", "```html\n" + newer.substring(0, 40))).put(m("user", "make it red"));
        int hk = ChatContext.keepFrom(h2, budget, k);
        check(newer.equals(ChatContext.lostPage(h2, hk, newer)), "a stopped start of the page is not the page");
        check(!ChatContext.withPage(h2, hk, newer, room).getJSONObject(1).getString("content").startsWith("```"), "the piece is left out");
        // Too long to be written again: nothing is sent in its place.
        check(ChatContext.withPage(c, k, page.replace("draw();", "draw();draw();"), room) == null, "a page that does not fit twice");
        check(ChatContext.withPage(new JSONArray(before).put(m("assistant", "ok")).put(m("user", "z".repeat(6000))), k, newer, room) == null, "a long request");
        check(ChatContext.lostPage(h, from, null) == null && ChatContext.lostPage(small, 1, null) == null, "no page");
        check(ChatContext.lostPage(new JSONArray(before).put(m("assistant", "x")), k, null) == null, "not after a reply");
        System.out.println("ChatContextTest ok");
    }
}
