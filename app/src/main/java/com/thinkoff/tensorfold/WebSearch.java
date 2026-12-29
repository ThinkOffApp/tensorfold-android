package com.thinkoff.tensorfold;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Web search through Brave or Tavily with the user's own key; the key tells which one it is. It is the one tool whose
 * input leaves the phone, so the model is told about it only while a key is saved, and a request carries the search
 * words and nothing else: no chat, no name, nothing about the phone. Mirrors WebSearchCore.swift on the iPhone.
 *
 * Building the request body and reading the answer are plain functions, tested on the JVM without a key.
 */
final class WebSearch {
    private WebSearch() {}

    static final String ENDPOINT = "https://api.tavily.com/search";
    /** Brave's search made for language models: the passages of each page that fit the question, not whole pages. */
    static final String BRAVE_ENDPOINT = "https://api.search.brave.com/res/v1/llm/context";
    static final String TAVILY = "Tavily", BRAVE = "Brave";

    /** Every Tavily key starts with "tvly-"; any other key is Brave's. */
    static String service(String key) {
        return key.startsWith("tvly-") ? TAVILY : BRAVE;
    }

    static String signup(String service) {
        return service.equals(BRAVE) ? "https://api-dashboard.search.brave.com/" : "https://app.tavily.com/";
    }

    /** The service refuses longer queries; a spoken question is far shorter. */
    static final int LONGEST_QUERY = 300;
    /** Characters of each page extract given to the model: every sentence is prefill time before the reply. */
    static final int EXTRACT_CHARS = 600;

    /** Kept in its own private file; the app has backups off, so the key stays on this phone. */
    private static final String FILE = "web_search";
    private static final String CHOSEN = "service";

    private static String slot(String service) {
        return service.equals(BRAVE) ? "brave_key" : "tavily_key";
    }

    static String key(Context c, String service) {
        String k = c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(slot(service), "");
        return k == null || k.trim().isEmpty() ? null : k.trim();
    }

    /** The key the next search uses: the picked service's, or the other one's when that has none. */
    static String key(Context c) {
        String picked = c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(CHOSEN, BRAVE);
        String k = key(c, picked);
        return k != null ? k : key(c, picked.equals(BRAVE) ? TAVILY : BRAVE);
    }

    static void choose(Context c, String service) {
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(CHOSEN, service).apply();
    }

    /** Saves the key with the service it belongs to and picks that service. */
    static void saveKey(Context c, String key) {
        String k = key.trim();
        if (k.isEmpty()) return;
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(slot(service(k)), k)
                .putString(CHOSEN, service(k)).apply();
    }

    static void removeKeys(Context c) {
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().clear().apply();
    }

    static final class Page {
        final String title, url, text;
        /** The page's date as the service gives it, or "". */
        final String date;

        Page(String title, String url, String text) {
            this(title, url, text, "");
        }

        Page(String title, String url, String text, String date) {
            this.title = title;
            this.url = url;
            this.text = text;
            this.date = date;
        }
    }

    /**
     * News words: the search keeps to pages from the last day (then any day, if none). Not for prices or weather:
     * the service's date filter drops pages that are updated in place, such as quote and forecast pages (its docs,
     * checked by a reviewer 14 Dec 2026). Live prices come from market_quote instead.
     */
    private static final java.util.regex.Pattern FRESH = java.util.regex.Pattern.compile(
            "\\b(news|breaking|headlines?|latest|announced|tonight|this (morning|afternoon|evening))\\b",
            java.util.regex.Pattern.CASE_INSENSITIVE);
    /** Words about markets: the service's finance search. */
    private static final java.util.regex.Pattern MARKET = java.util.regex.Pattern.compile(
            "\\b(price|prices|stock|stocks|shares?|index|nasdaq|dow|s&p|ftse|dax|omx|market|markets|bitcoin|btc|ethereum"
                    + "|exchange rate|crypto)\\b", java.util.regex.Pattern.CASE_INSENSITIVE);

    static boolean fresh(String query) {
        return query != null && FRESH.matcher(query).find();
    }

    static final class Answer {
        final String summary;
        final List<Page> pages;

        Answer(String summary, List<Page> pages) {
            this.summary = summary;
            this.pages = pages;
        }
    }

    /** A failure the model is told about in plain words. */
    static final class Failure extends Exception {
        Failure(String why) {
            super(why);
        }
    }

    static String query(String raw) {
        String q = raw == null ? "" : raw.trim();
        return q.length() > LONGEST_QUERY ? q.substring(0, LONGEST_QUERY) : q;
    }

    static String body(String query) throws JSONException {
        // Three results, without the service's own written answer (the model on the phone writes it), at the "fast"
        // depth: both save waiting, at the same price.
        return new JSONObject().put("query", query(query)).put("search_depth", "fast")
                .put("max_results", 3).put("include_answer", false).toString();
    }

    /**
     * Brave's question: the words (at most 75, by its rules), any country, and the smallest amount of text that still
     * covers a few pages. News keeps to the last week.
     */
    static String braveBody(String query, boolean news) throws JSONException {
        String[] words = query(query).split("\\s+");
        StringBuilder q = new StringBuilder();
        for (int i = 0; i < words.length && i < 75; i++) q.append(i == 0 ? "" : " ").append(words[i]);
        JSONObject o = new JSONObject().put("q", q.toString()).put("country", "ALL").put("maximum_number_of_tokens", 2048);
        if (news) o.put("freshness", "pw");
        return o.toString();
    }

    /** The first three pages with text, each with the passages Brave chose from it and the page's date. */
    static Answer readBrave(int status, String body) throws Failure {
        JSONObject json = null;
        try {
            json = new JSONObject(body);
        } catch (JSONException ignored) {
        }
        if (status != 200) {
            JSONObject error = json == null ? null : json.optJSONObject("error");
            String code = error == null ? "" : error.optString("code", "");
            if (code.equals("SUBSCRIPTION_TOKEN_INVALID") || code.equals("SUBSCRIPTION_NOT_FOUND") || code.equals("OPTION_NOT_IN_PLAN")
                    || code.equals("RESOURCE_NOT_ALLOWED") || status == 401 || status == 403)
                throw new Failure("the search service did not accept the key; the user can check it in Settings");
            if (code.equals("QUOTA_LIMITED") || code.equals("USAGE_LIMIT_EXCEEDED") || code.equals("CREDIT_EXHAUSTED") || status == 402)
                throw new Failure("the search key has no searches left this month");
            if (status == 429) throw new Failure("the search service is busy; the user can try again in a moment");
            throw new Failure("the search service answered with error " + status);
        }
        if (json == null) throw new Failure("the search service's answer could not be read");
        JSONObject grounding = json.optJSONObject("grounding");
        JSONArray found = grounding == null ? null : grounding.optJSONArray("generic");
        JSONObject sources = json.optJSONObject("sources");
        List<Page> pages = new ArrayList<>();
        for (int i = 0; found != null && i < found.length() && pages.size() < 3; i++) {
            JSONObject r = found.optJSONObject(i);
            JSONArray snippets = r == null ? null : r.optJSONArray("snippets");
            if (snippets == null) continue;
            StringBuilder text = new StringBuilder();
            for (int k = 0; k < snippets.length(); k++) text.append(k == 0 ? "" : " ").append(snippets.optString(k, ""));
            if (text.toString().trim().isEmpty()) continue;
            String url = r.optString("url", "");
            JSONObject source = sources == null ? null : sources.optJSONObject(url);
            JSONArray age = source == null ? null : source.optJSONArray("age");
            pages.add(new Page(r.optString("title", ""), url, text.toString().trim(),
                    age == null || age.isNull(1) ? "" : age.optString(1, "")));
        }
        return new Answer("", pages);
    }

    static Answer read(int status, String body) throws Failure {
        if (status == 401 || status == 403)
            throw new Failure("the search service did not accept the key; the user can check it in Settings");
        if (status == 429 || status == 432 || status == 433)
            throw new Failure("the search key has no searches left this month");
        if (status != 200) throw new Failure("the search service answered with error " + status);
        try {
            JSONObject json = new JSONObject(body);
            List<Page> pages = new ArrayList<>();
            JSONArray results = json.optJSONArray("results");
            if (results != null) {
                for (int i = 0; i < results.length(); i++) {
                    JSONObject r = results.optJSONObject(i);
                    if (r == null) continue;
                    String text = r.optString("content", "");
                    if (text.trim().isEmpty()) continue;
                    pages.add(new Page(r.optString("title", ""), r.optString("url", ""), text));
                }
            }
            String summary = json.isNull("answer") ? "" : json.optString("answer", "");
            return new Answer(summary, pages);
        } catch (JSONException e) {
            throw new Failure("the search service's answer could not be read");
        }
    }

    /** The tool message the model reads: the service's answer, then each page with its address. */
    static String forModel(String query, Answer a) {
        if (a.summary.isEmpty() && a.pages.isEmpty())
            return "The web search for \"" + query + "\" found nothing. Tell the user, and answer from what you know if you can.";
        StringBuilder out = new StringBuilder("Web search results for \"" + query + "\" (from the internet, may be incomplete):\n");
        if (!a.summary.isEmpty()) out.append("Summary: ").append(a.summary).append('\n');
        for (int i = 0; i < a.pages.size(); i++) {
            Page p = a.pages.get(i);
            String text = p.text.length() > EXTRACT_CHARS ? p.text.substring(0, EXTRACT_CHARS) + "..." : p.text;
            out.append('[').append(i + 1).append("] ").append(p.title).append(" (").append(p.url)
                    .append(p.date.isEmpty() ? "" : ", published " + p.date).append("): ")
                    .append(text).append('\n');
        }
        return out.append("Answer the user's question from these results and name the sources you used.").toString();
    }

    /** The short line shown under the reply. */
    static String shown(String query, Answer a) {
        StringBuilder hosts = new StringBuilder();
        int n = 0;
        for (Page p : a.pages) {
            if (n == 3) break;
            try {
                String h = new URI(p.url).getHost();
                if (h == null) continue;
                if (h.startsWith("www.")) h = h.substring(4);
                hosts.append(n == 0 ? ": " : ", ").append(h);
                n++;
            } catch (Exception ignored) {
            }
        }
        return "Searched the web for \"" + query + "\"" + hosts;
    }

    /** One search over the network. Call it off the main thread. */
    static AgentTools.Result run(String key, AgentTools.Call c) {
        String q = query(c.args.get("query"));
        if (q.isEmpty()) return AgentTools.Result.refused("the search words are empty");
        if (key == null) return AgentTools.Result.refused("web search has no key; the user can add one in Settings");
        try {
            long began = System.nanoTime();
            Answer a = search(key, q);
            String took = String.format(java.util.Locale.US, " (%s, %.1f s)", service(key), (System.nanoTime() - began) / 1e9);
            return new AgentTools.Result(forModel(q, a), "🌐 " + shown(q, a) + took, true);
        } catch (Failure f) {
            return new AgentTools.Result("Not done: " + f.getMessage() + ". Tell the user.", "🌐 Web search failed: " + f.getMessage(), true);
        } catch (Exception e) {
            return new AgentTools.Result("Not done: the web search failed. Tell the user.", "🌐 Web search failed", true);
        }
    }

    private static Answer search(String key, String q) throws Failure, JSONException {
        if (service(key).equals(TAVILY)) {
            String[] r = post(key, body(q));
            return read(Integer.parseInt(r[0]), r[1]);
        }
        boolean news = fresh(q);
        String[] r = post(key, braveBody(q, news));
        Answer a = readBrave(Integer.parseInt(r[0]), r[1]);
        // No news from the last week: any day beats no answer.
        if (!news || !a.pages.isEmpty()) return a;
        r = post(key, braveBody(q, false));
        return readBrave(Integer.parseInt(r[0]), r[1]);
    }

    private static String[] post(String key, String body) throws Failure {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(service(key).equals(BRAVE) ? BRAVE_ENDPOINT : ENDPOINT).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Accept", "application/json");
            if (service(key).equals(BRAVE)) conn.setRequestProperty("X-Subscription-Token", key);
            else conn.setRequestProperty("Authorization", "Bearer " + key);
            return send(conn, body);
        } catch (java.net.SocketTimeoutException e) {
            throw new Failure("the search service did not answer; the user can try again in a moment");
        } catch (IOException e) {
            throw new Failure("the phone could not reach the search service (no connection)");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    /** Sends the body and reads the answer: {status, text}. Also for the built-in search (BuiltInSearch). */
    static String[] send(HttpURLConnection conn, String body) throws IOException {
        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.getBytes(StandardCharsets.UTF_8));
        }
        int status = conn.getResponseCode();
        InputStream in = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
        String text = "";
        if (in != null) {
            try (InputStream s = in) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] chunk = new byte[8192];
                int r;
                while ((r = s.read(chunk)) > 0 && buf.size() < 1 << 20) buf.write(chunk, 0, r);
                text = buf.toString("UTF-8");
            }
        }
        return new String[]{String.valueOf(status), text};
    }
}
