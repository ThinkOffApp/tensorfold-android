package com.thinkoff.tensorfold;

import org.json.JSONObject;

/** Request body, answer reading and the tool line: same cases as WebSearchCoreTests on the iPhone. */
public final class WebSearchTest {
    private static void check(boolean value, String what) {
        if (!value) throw new AssertionError(what);
    }

    private static String failure(int status, String body) {
        try {
            WebSearch.read(status, body);
            return null;
        } catch (WebSearch.Failure f) {
            return f.getMessage();
        }
    }

    public static void main(String[] args) throws Exception {
        JSONObject body = new JSONObject(WebSearch.body("  oil price today \n"));
        check(body.getString("query").equals("oil price today"), "query " + body);
        check(body.length() == 4 && body.getInt("max_results") == 3 && !body.getBoolean("include_answer") && body.getString("search_depth").equals("fast"), "body " + body);
        StringBuilder longQ = new StringBuilder();
        for (int i = 0; i < 400; i++) longQ.append('a');
        check(new JSONObject(WebSearch.body(longQ.toString())).getString("query").length() == WebSearch.LONGEST_QUERY, "long query cut");

        String json = "{\"answer\":\"Brent is about $71.\",\"results\":["
                + "{\"title\":\"Oil\",\"url\":\"https://www.example.com/oil\",\"content\":\"Brent crude traded at $71.\"},"
                + "{\"title\":\"Empty\",\"url\":\"https://e.org\",\"content\":\"  \"}]}";
        WebSearch.Answer a = WebSearch.read(200, json);
        check(a.summary.equals("Brent is about $71."), "summary " + a.summary);
        check(a.pages.size() == 1 && a.pages.get(0).url.equals("https://www.example.com/oil"), "pages " + a.pages.size());
        check(WebSearch.shown("oil", a).equals("Searched the web for \"oil\": example.com"), "shown " + WebSearch.shown("oil", a));
        String forModel = WebSearch.forModel("oil", a);
        check(forModel.contains("Summary: Brent is about $71."), "forModel summary");
        check(forModel.contains("[1] Oil (https://www.example.com/oil): Brent crude traded at $71."), "forModel page");
        check(WebSearch.forModel("x", new WebSearch.Answer("", new java.util.ArrayList<>())).contains("found nothing"), "empty");
        check(WebSearch.read(200, "{\"answer\":null,\"results\":[]}").summary.isEmpty(), "null answer");

        check(WebSearch.service("tvly-a").equals("Tavily") && WebSearch.service("BSAa").equals("Brave"), "service by key");
        JSONObject brave = new JSONObject(WebSearch.braveBody("  latest news\n Helsinki ", true));
        check(brave.length() == 4 && brave.getString("q").equals("latest news Helsinki") && brave.getString("freshness").equals("pw"), "brave " + brave);
        check(!new JSONObject(WebSearch.braveBody("capital of Finland", false)).has("freshness"), "no date filter");
        WebSearch.Answer b = WebSearch.readBrave(200, "{\"grounding\":{\"generic\":["
                + "{\"url\":\"https://www.example.com/a\",\"title\":\"A\",\"snippets\":[\"First.\",\"Second.\"]},"
                + "{\"url\":\"https://e.org\",\"title\":\"Empty\",\"snippets\":[]},"
                + "{\"url\":\"https://b.org\",\"title\":\"B\",\"snippets\":[\"Bee.\"]},"
                + "{\"url\":\"https://c.org\",\"title\":\"C\",\"snippets\":[\"Sea.\"]},"
                + "{\"url\":\"https://d.org\",\"title\":\"D\",\"snippets\":[\"Dee.\"]}],\"map\":[]},"
                + "\"sources\":{\"https://www.example.com/a\":{\"age\":[\"Monday, December 14, 2026\",\"2026-12-14\",\"3 days ago\"]}}}");
        check(b.pages.size() == 3 && b.pages.get(0).text.equals("First. Second.") && b.pages.get(1).date.isEmpty(), "brave pages");
        check(WebSearch.forModel("x", b).contains("[1] A (https://www.example.com/a, published 2026-12-14): First. Second."), "brave date");
        String[][] failures = {{"422", "SUBSCRIPTION_TOKEN_INVALID", "did not accept the key"}, {"429", "QUOTA_LIMITED", "no searches left"},
                {"429", "RATE_LIMITED", "busy"}, {"500", "", "error 500"}};
        for (String[] f : failures) {
            try {
                WebSearch.readBrave(Integer.parseInt(f[0]), "{\"error\":{\"code\":\"" + f[1] + "\"}}");
                check(false, "brave " + f[1]);
            } catch (WebSearch.Failure e) {
                check(e.getMessage().contains(f[2]), "brave " + f[1] + ": " + e.getMessage());
            }
        }

        check(failure(401, "").contains("did not accept the key"), "401");
        check(failure(432, "").contains("no searches left"), "432");
        check(failure(500, "").contains("error 500"), "500");
        check(failure(200, "nope").contains("could not be read"), "unreadable");

        java.util.Date d = new java.util.Date(1796954400000L);
        check(!AgentTools.systemBlock(d).contains("web_search"), "offered without a key");
        check(AgentTools.systemBlock(d, true).contains("\nweb_search: query"), "not offered with a key");
        AgentTools.Parsed p = AgentTools.parse("<tool_call>\n<function=web_search>\n<parameter=query>\nweather Berlin\n</parameter>\n</function>\n</tool_call>");
        check(p.calls.size() == 1 && p.calls.get(0).name.equals("web_search"), "parse");
        AgentTools.Result none = WebSearch.run(null, p.calls.get(0));
        check(none.forModel.contains("no key"), "no key " + none.forModel);
        System.out.println("WebSearchTest: all checks passed");
    }
}
