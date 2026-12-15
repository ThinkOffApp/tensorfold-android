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
        check(body.length() == 4 && body.getInt("max_results") == 3 && body.getBoolean("include_answer"), "body " + body);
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
