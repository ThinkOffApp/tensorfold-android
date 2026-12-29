package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * The built-in web search's request, answers, count and words (26 Dec 2026: 10 searches on the free day, then
 * 300 a month with Premium, through our server to Brave). Pure, tested; BuiltInSearch does the asking and the keeping.
 */
final class BuiltInSearchCore {
    private BuiltInSearchCore() {}

    static final int DAY_LIMIT = 10, MONTH_LIMIT = 300, REPLY_LIMIT = 3;
    static final String PREMIUM = "premium", DAY = "day";

    /**
     * The server's address. A debug build asks only the one it was given ({@code dev}) and never the live one: empty
     * without it, and then there is no built-in search.
     */
    static String base(boolean debug, String dev) { return debug ? dev : "https://premium.localfrontier.app"; }

    /** The words, which kind of search, and what shows that this phone may ask: nothing else leaves the phone. */
    static String request(String query, String plan, String proof) throws JSONException {
        String q = words(query);
        return new JSONObject().put("q", q).put("news", WebSearch.fresh(q)).put("platform", "android")
                .put("plan", plan).put("proof", proof).toString();
    }

    static String words(String raw) {
        return WebSearch.query(raw == null ? "" : raw.replaceAll("\\s+", " ")).trim();
    }

    /** What stands for this phone on the free day: a hash, so the server never gets Android's own id. */
    static String dayId(String androidId) {
        return androidId == null || androidId.trim().isEmpty() ? null : sha256("localfrontier-search:" + androidId);
    }

    static String sha256(String s) {
        try {
            StringBuilder hex = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)))
                hex.append(String.format(Locale.ROOT, "%02x", b & 0xff));
            return hex.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);   // every Android has it
        }
    }

    /** What the server last said: {@code used} of {@code limit}, and when they come back (0: never, or not said). */
    static final class Count {
        final int used, limit;
        final long resets;

        Count(int used, int limit, long resets) {
            this.used = used;
            this.limit = limit;
            this.resets = resets;
        }

        int left() { return Math.max(0, limit - used); }

        /** A paid month that has ended says nothing about the next one. */
        boolean current(String plan, long now) { return limit > 0 && (plan.equals(DAY) || now < resets); }
    }

    static Count count(String body) {
        try {
            JSONObject o = new JSONObject(body);
            if (!o.has("used") || o.optInt("limit", 0) <= 0) return null;
            long resets = 0;
            try {
                if (!o.isNull("resets")) resets = Instant.parse(o.optString("resets")).toEpochMilli();
            } catch (java.time.DateTimeException ignored) {
            }
            return new Count(o.optInt("used"), o.optInt("limit"), resets);
        } catch (JSONException e) {
            return null;
        }
    }

    /** No search: in one line for the model, one for the user, and whether Premium would bring it back. */
    static final class No extends Exception {
        final boolean premium;
        private final String then;

        No(String why, String then, boolean premium) {
            super(why);
            this.then = then;
            this.premium = premium;
        }

        AgentTools.Result result() {
            return new AgentTools.Result("Not done: " + getMessage() + ". Tell the user in one short sentence" + (then.isEmpty() ? "" : " that " + then)
                    + ". Do not make up search results.", "🌐 No web search: " + getMessage() + (then.isEmpty() ? "" : "; "
                    + then.replace("their own", "your own").replace("they can", "you can")), true, null, premium);
        }
    }

    private static No ask(String why) {
        return new No(why, "web search works again with Premium, or with their own key in Settings, Accounts and web", true);
    }

    static No monthUsed(int limit, long resets, ZoneId zone) {
        return new No("the " + limit + " web searches of this month are used",
                "they come back " + (resets > 0 ? "on " + date(resets, zone) : "with the next paid month"), false);
    }

    private static No dayUsed(int limit) { return ask("the " + limit + " free web searches are used"); }

    /** What this phone knows already is not asked again, so no words leave it for a sure no. Null: ask the server. */
    static No before(String plan, boolean dayOver, Count known, long now, ZoneId zone) {
        if (plan.equals(DAY) && dayOver) return ask("the free day is over");
        if (known == null || !known.current(plan, now) || known.left() > 0) return null;
        return plan.equals(DAY) ? dayUsed(known.limit) : monthUsed(known.limit, known.resets, zone);
    }

    /** {@code {"error": "code"}}; empty when the answer is not our server's own. */
    private static String code(String body) {
        try {
            return new JSONObject(body).optString("error", "");
        } catch (JSONException e) {
            return "";
        }
    }

    /**
     * The server says this phone's free day is over: the app remembers it and does not ask again. Only in the server's
     * own words, for a web host may answer 402 by itself.
     */
    static boolean dayEnded(int status, String body, String plan) {
        return status == 402 && plan.equals(DAY) && code(body).equals("ended");
    }

    /** An answer other than 200. */
    static No failure(int status, String body, String plan, ZoneId zone) {
        String code = code(body);
        switch (code) {
            case "used_up": {
                Count c = count(body);
                return plan.equals(DAY) ? dayUsed(c == null ? DAY_LIMIT : c.limit)
                        : monthUsed(c == null ? MONTH_LIMIT : c.limit, c == null ? 0 : c.resets, zone);
            }
            case "ended": return ask(plan.equals(DAY) ? "the free day is over" : "the Premium subscription has ended");
            case "testing": return new No("the built-in web search is not part of test versions", "", false);
            case "proof": return new No(plan.equals(DAY) ? "the search server could not confirm this phone"
                    : "the search server could not confirm the Premium subscription", "they can try again later", false);
            case "slow": return new No("too many searches in a short time", "they can try again in a moment", false);
            case "invalid": return new No("the search server could not read the request", "", false);
            default: return new No("the built-in web search is not available right now" + (code.isEmpty() ? " (error " + status + ")" : ""),
                    "they can try again later", false);
        }
    }

    /** How a search is remembered among a question's tool calls: the same words are the same search. */
    static String key(AgentTools.Call c) {
        return c.name + "|" + words(c.args.get("query")).toLowerCase(Locale.ROOT);
    }

    /**
     * The searches of one reply that are not sent, each with the line the model gets as its result: the same search as one
     * in {@code made} (the question's calls so far) or earlier in this reply, and all after the first three. Each one
     * sent counts for the user.
     */
    static Map<AgentTools.Call, String> notRun(List<AgentTools.Call> calls, Collection<String> made) {
        Map<AgentTools.Call, String> out = new IdentityHashMap<>();
        Set<String> seen = new HashSet<>(made);
        int run = 0;
        for (AgentTools.Call c : calls) {
            if (!c.name.equals("web_search")) continue;
            if (!seen.add(key(c))) out.put(c, "Not done: the same search was already made for this question. Use its result.");
            else if (run == REPLY_LIMIT) out.put(c, "Not done: at most " + REPLY_LIMIT + " web searches run for one reply. Use the results of the others.");
            else run++;
        }
        return out;
    }

    /** Why web_search or market_quote does not run now, on a phone that is offered the built-in search and has no key. */
    static String unavailable(String tool, boolean chosen) {
        boolean quote = tool.equals("market_quote");
        return chosen ? (quote ? "live quotes are" : "web search is") + " not available right now"
                : quote ? "live quotes need web search. Turn it on in Settings, Accounts and web" : "web search is off. Turn it on in Settings, Accounts and web";
    }

    /** In the guide on the download card: built in only where Settings has the switch. */
    static String guide(boolean offered) {
        return "You can add web search in Settings, " + (offered ? "built in or with your own key." : "with your own key.");
    }

    static String date(long time, ZoneId zone) {
        return DateTimeFormatter.ofPattern("d MMMM", Locale.US).withZone(zone).format(Instant.ofEpochMilli(time));
    }

    /** What stays of a search in the saved chat: Brave does not allow keeping its passages. */
    static String kept(String query, WebSearch.Answer a) {
        if (a.pages.isEmpty()) return null;
        StringBuilder out = new StringBuilder("Web search for \"" + query + "\" found: ");
        for (int i = 0; i < a.pages.size(); i++) out.append(i == 0 ? "" : ", ").append(a.pages.get(i).url);
        return out.append(". The text of the pages is not kept in a saved chat; search again if it is needed.").toString();
    }

    /**
     * The history as it is written to disk: the results of built-in searches are replaced by their one-line notes
     * ({@code kept}: result to note). The running chat, which the engine has read, is not changed.
     */
    static JSONArray forDisk(JSONArray history, Map<String, String> kept) throws JSONException {
        if (kept.isEmpty()) return history;
        JSONArray out = new JSONArray();
        for (int i = 0; i < history.length(); i++) {
            JSONObject m = history.optJSONObject(i);
            String note = m != null && "tool".equals(m.optString("role")) ? kept.get(m.optString("content")) : null;
            out.put(note == null ? history.opt(i) : new JSONObject().put("role", "tool").put("content", note));
        }
        return out;
    }

    /** Under the switch in Settings: where the words go, what it costs and what is left. */
    static String settings(boolean premium, BridgeDay.State day, Count known, long now, ZoneId zone) {
        String s = "No key needed. The search words go through our server to Brave, with proof of your free day or Premium. "
                + "Our server keeps no words and no results. Live prices come from Yahoo Finance. Only in your own chats. ";
        s += premium ? MONTH_LIMIT + " searches a month with Premium." : DAY_LIMIT + " searches on the free day, then " + MONTH_LIMIT + " a month with Premium.";
        String plan = premium ? PREMIUM : DAY;
        Count c = known != null && known.current(plan, now) ? known : null;
        if (premium) return c == null ? s : s + (c.left() > 0 ? " " + c.left() + " of " + c.limit + " left until " + date(c.resets, zone) + "."
                : " All are used, they come back on " + date(c.resets, zone) + ".");
        if (day == BridgeDay.State.OVER) return s + " Your free day is over.";
        if (c == null) c = new Count(0, DAY_LIMIT, 0);
        return s + (c.left() > 0 ? " " + c.left() + " of " + c.limit + " left." : " The free searches are used.");
    }
}
