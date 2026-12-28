package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The built-in web search without the network: request, day id, count, refusals, saved chat, the Settings line. */
public final class BuiltInSearchCoreTest {
    static int n;
    static void check(boolean ok, String what) { n++; if (!ok) throw new AssertionError(what); }

    static final ZoneId UTC = ZoneId.of("UTC");
    static final String DAY = BuiltInSearchCore.DAY, PREMIUM = BuiltInSearchCore.PREMIUM;

    static AgentTools.Result failed(int status, String body, String plan) {
        return BuiltInSearchCore.failure(status, body, plan, UTC).result();
    }

    static AgentTools.Call search(String q) {
        return new AgentTools.Call("web_search", new HashMap<>(Map.of("query", q)));
    }

    /** The numbers of the calls that are not sent. */
    static String notRun(List<AgentTools.Call> calls, List<String> made) {
        Map<AgentTools.Call, String> no = BuiltInSearchCore.notRun(calls, made);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < calls.size(); i++) if (no.containsKey(calls.get(i))) out.append(i);
        for (String line : no.values()) check(line.startsWith("Not done: ") && !line.contains("\n"), "one plain line " + line);
        return out.toString();
    }

    public static void main(String[] args) throws Exception {
        final long now = Instant.parse("2026-12-26T12:00:00Z").toEpochMilli(), back = Instant.parse("2027-01-26T10:00:00Z").toEpochMilli();

        // A debug build never asks the live server; a release asks nothing else.
        check(BuiltInSearchCore.base(true, "").isEmpty() && BuiltInSearchCore.base(true, "http://10.0.2.2:8787").equals("http://10.0.2.2:8787"), "debug");
        check(BuiltInSearchCore.base(false, "").equals("https://premium.localfrontier.app")
                && BuiltInSearchCore.base(false, "http://10.0.2.2:8787").equals("https://premium.localfrontier.app"), "release");

        // Only what the contract names goes out.
        JSONObject r = new JSONObject(BuiltInSearchCore.request("  latest news\n Helsinki ", DAY, "p"));
        check(r.length() == 5 && r.getString("q").equals("latest news Helsinki") && r.getBoolean("news")
                && r.getString("platform").equals("android") && r.getString("plan").equals("day") && r.getString("proof").equals("p"), "request " + r);
        check(!new JSONObject(BuiltInSearchCore.request("capital of Finland", PREMIUM, "p")).getBoolean("news"), "no news");
        String words = BuiltInSearchCore.words("ab ".repeat(200));
        check(words.length() <= 300 && words.equals(words.trim()) && BuiltInSearchCore.words(null).isEmpty(), "at most 300, trimmed");

        // printf 'localfrontier-search:0123456789abcdef' | shasum -a 256
        check(BuiltInSearchCore.dayId("0123456789abcdef").equals("b482767a67f8023d5185731a6848297ec4fcb1d1e63d6e85f03f2ebb92c3f9ea"), "day id " + BuiltInSearchCore.dayId("0123456789abcdef"));
        check(BuiltInSearchCore.dayId(null) == null && BuiltInSearchCore.dayId("") == null, "no id, no hash");

        String ok = "{\"grounding\":{\"generic\":[{\"title\":\"A\",\"url\":\"https://www.example.com/a\",\"snippets\":[\"Secret passage.\"]},"
                + "{\"title\":\"B\",\"url\":\"https://b.org\",\"snippets\":[\"Bee.\"]}]},"
                + "\"sources\":{\"https://www.example.com/a\":{\"age\":[null,\"2026-12-26\"]}},\"used\":4,\"limit\":10,\"resets\":null}";
        BuiltInSearchCore.Count c = BuiltInSearchCore.count(ok);
        check(c.used == 4 && c.limit == 10 && c.left() == 6 && c.resets == 0, "day count");
        check(BuiltInSearchCore.count("{\"used\":1,\"limit\":300,\"resets\":\"2027-01-26T10:00:00Z\"}").resets == back, "resets");
        check(BuiltInSearchCore.count("{\"error\":\"slow\"}") == null && BuiltInSearchCore.count("<html>") == null, "no count");
        WebSearch.Answer a = WebSearch.readBrave(200, ok);
        check(a.pages.size() == 2 && a.pages.get(0).date.equals("2026-12-26"), "read by the Brave reader");

        // Known already: nothing is sent.
        check(BuiltInSearchCore.before(DAY, false, null, now, UTC) == null && BuiltInSearchCore.before(DAY, false, c, now, UTC) == null, "may search");
        BuiltInSearchCore.No over = BuiltInSearchCore.before(DAY, true, c, now, UTC);
        check(over.premium && over.result().premium && over.result().forModel.contains("free day is over") && over.result().forModel.contains("Premium")
                && over.result().forModel.contains("own key") && !over.result().forModel.contains("\n"), "day over " + over.result().forModel);
        check(over.result().answer && over.result().failed() && over.result().shown.contains("your own key") && over.result().kept == null, "shown " + over.result().shown);
        BuiltInSearchCore.Count ten = new BuiltInSearchCore.Count(10, 10, 0), all = new BuiltInSearchCore.Count(300, 300, back);
        check(BuiltInSearchCore.before(DAY, false, ten, now, UTC).result().forModel.contains("10 free web searches are used"), "ten used");
        BuiltInSearchCore.No month = BuiltInSearchCore.before(PREMIUM, false, all, now, UTC);
        check(!month.premium && month.result().forModel.contains("300") && month.result().forModel.contains("26 January"), "month used " + month.result().forModel);
        check(BuiltInSearchCore.before(PREMIUM, false, all, back, UTC) == null, "a new month");
        check(BuiltInSearchCore.before(PREMIUM, true, null, now, UTC) == null, "Premium goes on after the free day");
        check(BuiltInSearchCore.before(PREMIUM, false, new BuiltInSearchCore.Count(300, 300, 0), now, UTC) == null, "no date: the server is asked");

        // The server's no.
        check(failed(429, "{\"error\":\"used_up\",\"used\":10,\"limit\":10,\"resets\":null}", DAY).premium, "used_up on the day");
        AgentTools.Result m = failed(429, "{\"error\":\"used_up\",\"used\":300,\"limit\":300,\"resets\":\"2027-01-26T10:00:00Z\"}", PREMIUM);
        check(!m.premium && m.forModel.contains("26 January") && m.shown.contains("26 January"), "used_up in the month");
        check(failed(402, "{\"error\":\"ended\"}", DAY).premium && failed(402, "{\"error\":\"ended\"}", PREMIUM).forModel.contains("subscription has ended"), "ended");
        for (String[] f : new String[][]{{"401", "proof", "confirm"}, {"403", "testing", "test versions"}, {"429", "slow", "short time"},
                {"503", "unavailable", "not available"}, {"400", "invalid", "read the request"}}) {
            AgentTools.Result x = failed(Integer.parseInt(f[0]), "{\"error\":\"" + f[1] + "\"}", DAY);
            check(!x.premium && x.failed() && x.forModel.contains(f[2]), f[1] + " " + x.forModel);
        }
        check(failed(502, "<html>", DAY).forModel.contains("502"), "no JSON");

        // A free day that the server says is over stays over; a 402 that is not the server's own says nothing.
        check(BuiltInSearchCore.dayEnded(402, "{\"error\":\"ended\"}", DAY), "the day is over");
        check(!BuiltInSearchCore.dayEnded(402, "{\"error\":\"ended\"}", PREMIUM), "a subscription that ended is not the free day");
        for (String body : new String[]{"", "<html>Payment required</html>", "{\"error\":{\"code\":\"402\",\"message\":\"DEPLOYMENT_DISABLED\"}}", "{}"}) {
            check(!BuiltInSearchCore.dayEnded(402, body, DAY) && BuiltInSearchCore.count(body) == null, "nothing to remember from " + body);
            check(!failed(402, body, DAY).premium && failed(402, body, DAY).forModel.contains("try again later"), "402 of the web host " + body);
        }
        check(!BuiltInSearchCore.dayEnded(503, "{\"error\":\"unavailable\"}", DAY) && !BuiltInSearchCore.dayEnded(429, "{\"error\":\"used_up\"}", DAY), "other answers");
        check(BuiltInSearchCore.before(DAY, true, null, now, UTC).result().forModel.contains("free day is over")
                && BuiltInSearchCore.before(DAY, true, ten, now, UTC).result().forModel.contains("free day is over"), "over, not \"10 used\"");

        // One reply: the same search once, and three at most.
        List<AgentTools.Call> calls = new ArrayList<>(Arrays.asList(search("Oil price"), search(" oil  price"), new AgentTools.Call("market_quote", new HashMap<>()),
                search("gas"), search("coal"), search("wind"), search("gas"), search("sun")));
        check(notRun(calls, new ArrayList<>()).equals("1567"), "first round " + notRun(calls, new ArrayList<>()));
        check(notRun(calls, Arrays.asList("web_search|gas", "market_quote|{}")).equals("1367"), "second round " + notRun(calls, Arrays.asList("web_search|gas", "market_quote|{}")));
        check(notRun(Arrays.asList(search("gas")), Arrays.asList(BuiltInSearchCore.key(search("Gas")))).equals("0"), "only a repeat");
        check(notRun(new ArrayList<>(), new ArrayList<>()).isEmpty() && notRun(Arrays.asList(search("a"), search("b"), search("c")), new ArrayList<>()).isEmpty(), "three run");
        StringBuilder reply = new StringBuilder();
        for (int i = 0; i < 12; i++) reply.append("<tool_call>\n<function=web_search>\n<parameter=query>\nword ").append(i % 6).append("\n</parameter>\n</function>\n</tool_call>\n");
        List<AgentTools.Call> twelve = AgentTools.parse(reply.toString()).calls;
        check(twelve.size() == 12 && BuiltInSearchCore.notRun(twelve, new ArrayList<>()).size() == 9, "twelve calls, three searches");

        // No talk of a key where the built-in search is offered.
        for (String tool : new String[]{"web_search", "market_quote"}) {
            check(BuiltInSearchCore.unavailable(tool, true).endsWith("not available right now"), "on: " + tool);
            check(BuiltInSearchCore.unavailable(tool, false).contains("Turn it on in Settings") && !BuiltInSearchCore.unavailable(tool, false).contains("key"), "off: " + tool);
        }
        check(BuiltInSearchCore.guide(true).contains("built in or") && !BuiltInSearchCore.guide(false).contains("built in"), "the guide names only what is offered");

        // The saved chat has the words and the addresses, not the passages; the running chat is as it was.
        String result = WebSearch.forModel("oil", a), own = WebSearch.forModel("gas", a);
        Map<String, String> kept = new HashMap<>();
        kept.put(result, BuiltInSearchCore.kept("oil", a));
        JSONArray history = new JSONArray().put(new JSONObject().put("role", "user").put("content", "oil?"))
                .put(new JSONObject().put("role", "tool").put("content", result))
                .put(new JSONObject().put("role", "tool").put("content", own))
                .put(new JSONObject().put("role", "assistant").put("content", "It is high."));
        String before = history.toString();
        java.io.File dir = java.nio.file.Files.createTempDirectory("lf-search").toFile();
        String id = ChatStore.newId();
        ChatStore.save(dir, id, BuiltInSearchCore.forDisk(history, kept), new JSONArray().put(new JSONObject().put("role", "user").put("text", "oil?")), false, false, null);
        JSONArray saved = ChatStore.load(dir, id).getJSONArray("history");
        String note = saved.getJSONObject(1).getString("content");
        check(saved.length() == 4 && !note.contains("Secret passage") && !note.contains("\n") && note.contains("\"oil\"")
                && note.contains("https://www.example.com/a, https://b.org"), "note " + note);
        check(saved.getJSONObject(2).getString("content").equals(own), "a search with the user's own key is kept as before");
        check(history.toString().equals(before), "the running chat is unchanged");
        check(BuiltInSearchCore.forDisk(history, new HashMap<>()) == history, "nothing to replace");
        check(BuiltInSearchCore.kept("x", new WebSearch.Answer("", new java.util.ArrayList<>())) == null, "found nothing: nothing to hide");
        new java.io.File(dir, "chats/" + id + ".json").delete();
        new java.io.File(dir, "chats").delete();
        new java.io.File(dir, "current.txt").delete();
        dir.delete();

        // Settings: where the words go, the price, what is left.
        String s = BuiltInSearchCore.settings(false, BridgeDay.State.NOT_STARTED, null, now, UTC);
        check(s.contains("our server to Brave") && s.contains("10 searches on the free day") && s.contains("300 a month with Premium") && s.endsWith("10 of 10 left."), s);
        check(BuiltInSearchCore.settings(false, BridgeDay.State.RUNNING, c, now, UTC).endsWith("6 of 10 left."), "running");
        check(BuiltInSearchCore.settings(false, BridgeDay.State.RUNNING, ten, now, UTC).endsWith("The free searches are used."), "ten used");
        check(BuiltInSearchCore.settings(false, BridgeDay.State.OVER, c, now, UTC).endsWith("Your free day is over."), "over");
        check(BuiltInSearchCore.settings(true, BridgeDay.State.OVER, new BuiltInSearchCore.Count(4, 300, back), now, UTC).endsWith("296 of 300 left until 26 January."), "month");
        check(BuiltInSearchCore.settings(true, BridgeDay.State.OVER, all, now, UTC).endsWith("they come back on 26 January."), "month used");
        check(BuiltInSearchCore.settings(true, BridgeDay.State.OVER, all, back, UTC).endsWith("300 searches a month with Premium."), "a new month");
        System.out.println("BuiltInSearchCoreTest: " + n + " checks passed");
    }
}
