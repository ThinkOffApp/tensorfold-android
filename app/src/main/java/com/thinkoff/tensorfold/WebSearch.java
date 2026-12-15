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
 * Web search through Tavily with the user's own key (free plan: 1000 searches a month). It is the one tool whose
 * input leaves the phone, so the model is told about it only while a key is saved, and a request carries the search
 * words and nothing else: no chat, no name, nothing about the phone. Mirrors WebSearchCore.swift on the iPhone.
 *
 * Building the request body and reading the answer are plain functions, tested on the JVM without a key.
 */
final class WebSearch {
    private WebSearch() {}

    static final String ENDPOINT = "https://api.tavily.com/search";
    static final String SIGNUP = "https://app.tavily.com/";
    /** The service refuses longer queries; a spoken question is far shorter. */
    static final int LONGEST_QUERY = 300;
    /** Characters of each page extract given to the model: every sentence is prefill time before the reply. */
    static final int EXTRACT_CHARS = 600;

    /** Kept in its own private file; the app has backups off, so the key stays on this phone. */
    private static final String FILE = "web_search";
    private static final String KEY = "tavily_key";

    static String key(Context c) {
        String k = c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, "");
        return k == null || k.trim().isEmpty() ? null : k.trim();
    }

    static void saveKey(Context c, String key) {
        String k = key == null ? "" : key.trim();
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, k).apply();
    }

    static final class Page {
        final String title, url, text;

        Page(String title, String url, String text) {
            this.title = title;
            this.url = url;
            this.text = text;
        }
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
        // Three results and the service's short answer.
        return new JSONObject().put("query", query(query)).put("search_depth", "basic")
                .put("max_results", 3).put("include_answer", true).toString();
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
            out.append('[').append(i + 1).append("] ").append(p.title).append(" (").append(p.url).append("): ")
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
            Answer a = read(post(key, body(q)));
            return new AgentTools.Result(forModel(q, a), "🌐 " + shown(q, a), true);
        } catch (Failure f) {
            return new AgentTools.Result("Not done: " + f.getMessage() + ". Tell the user.", "🌐 Web search failed: " + f.getMessage(), true);
        } catch (Exception e) {
            return new AgentTools.Result("Not done: the web search failed. Tell the user.", "🌐 Web search failed", true);
        }
    }

    private static Answer read(String[] response) throws Failure {
        return read(Integer.parseInt(response[0]), response[1]);
    }

    private static String[] post(String key, String body) throws Failure {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(ENDPOINT).openConnection();
            conn.setRequestMethod("POST");
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(12000);
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("Authorization", "Bearer " + key);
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
        } catch (IOException e) {
            throw new Failure("the phone could not reach the search service (no connection)");
        } finally {
            if (conn != null) conn.disconnect();
        }
    }
}
