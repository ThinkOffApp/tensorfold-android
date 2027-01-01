package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.zip.GZIPInputStream;

/**
 * Every call to our own server, for the community. No Android classes, so the tests run it on the computer. It takes no
 * other key than one it made itself ({@code lfr_}), so the key of the person's own Rooms can never get here. The key goes
 * in a header, never in an address and never to another server: redirects are not followed. An answer that breaks off
 * is an error, never half an answer. Call it off the main thread.
 */
class HostedApi {
    private static final int CONNECT_MS = 8000, READ_MS = 20_000, WAIT_MS = 40_000, MAX_BYTES = 4_000_000;
    static final int WAIT_SECONDS = 25;

    final String base;
    private final String key, app;

    /** {@code key}: this phone's own for our server, or null for the calls that need none. {@code app}: see {@link #appHeader}. */
    HostedApi(String base, String key, String app) {
        if (key != null && !HostedCore.isPhoneKey(key)) throw new IllegalArgumentException("not a key for this server");
        this.base = base;
        this.key = key;
        this.app = app;
    }

    /** What this app is and what it can do: community/1 has house rules, Report, Block, Delete, Leave and "From the team". No phone model. */
    static String appHeader(int build) { return "android/" + build + " community/1"; }

    /** A refusal: the server's own code and sentence, or what the app says when there was no proper answer. */
    static final class Problem extends Exception {
        /** Codes of the app's own: no answer at all, an answer that is not the server's, this phone's own key not readable. */
        static final String OFFLINE = "offline", ANSWER = "answer", UNREAD = "unread";
        final int http, retryAfter;
        final String code;
        private final JSONObject more;

        Problem(int http, String code, String message, JSONObject more, int retryAfter) {
            super(message);
            this.http = http;
            this.code = code;
            this.more = more == null ? new JSONObject() : more;
            this.retryAfter = retryAfter;
        }

        /** What else the server said: suggestion, until, links_at, reason, terms_now. Empty when it did not. */
        String field(String name) { return HostedCore.text(more, name); }

        boolean is(String other) { return code.equals(other); }

        /** It may work by itself a little later. */
        boolean passing() { return is(OFFLINE) || is(ANSWER) || is("unavailable") || is("slow"); }
    }

    /** One call that can be ended from another thread: a waiting one, when the room or the app leaves the screen. */
    static final class Call {
        private HttpURLConnection at;
        private boolean ended;

        private synchronized void begin(HttpURLConnection c) throws IOException {
            if (ended) throw new IOException("ended");
            at = c;
        }

        /** Returns at once. */
        synchronized void end() {
            ended = true;
            HttpURLConnection c = at;
            at = null;
            // Closing a secure connection writes to it, which Android does not allow on the main thread.
            if (c != null) new Thread(c::disconnect, "hosted-end").start();
        }
    }

    // ── The public rooms ───────────────────────────────────────────────

    /** Asked after the tap on the card, without this phone's key. */
    HostedCore.PublicRooms publicRooms() throws Problem {
        JSONObject o = send("GET", "/public", null, false, READ_MS, null);
        try { return new HostedCore.PublicRooms(o); } catch (JSONException e) { throw noAnswer(200, 0); }
    }

    /** Name, terms and return code only for somebody who has no account yet. The name alone when the old one was given away. */
    HostedCore.Joined joinPublic(String slug, String name, String terms, String code) throws Problem {
        JSONObject o = send("POST", "/public/" + part(slug) + "/join", body("platform", "android", "agreed", true, "name", name, "terms", terms, "rooms_code", code));
        try { return new HostedCore.Joined(o); } catch (JSONException e) { throw noAnswer(200, 0); }
    }

    // ── Account ────────────────────────────────────────────────────────

    HostedCore.Account account() throws Problem { return account(send("GET", "/account", null)); }

    HostedCore.Account acceptTerms(String terms) throws Problem { return account(send("PATCH", "/account", body("terms", terms))); }

    void deleteAccount() throws Problem { send("DELETE", "/account", body("sure", "delete")); }

    void saveCode(String code, boolean only) throws Problem { send("PUT", "/account/code", body("code", code, "only", only)); }

    HostedCore.Account recover(String code) throws Problem { return account(send("POST", "/account/recover", body("platform", "android", "code", code))); }

    private static HostedCore.Account account(JSONObject o) throws Problem {
        try {
            HostedCore.Account a = new HostedCore.Account(o);
            if (a.name.isEmpty()) throw noAnswer(200, 0);
            return a;
        } catch (JSONException e) { throw noAnswer(200, 0); }
    }

    // ── Rooms ──────────────────────────────────────────────────────────

    /** Every room of this account on our server; {@code isPublic} marks the community. */
    java.util.List<HostedCore.Room> rooms() throws Problem {
        JSONArray in = send("GET", "/rooms", null).optJSONArray("rooms");
        if (in == null) throw noAnswer(200, 0);
        try {
            java.util.List<HostedCore.Room> all = new java.util.ArrayList<>();
            for (int i = 0; i < in.length(); i++) all.add(new HostedCore.Room(in.getJSONObject(i)));
            return all;
        } catch (JSONException e) { throw noAnswer(200, 0); }
    }

    HostedCore.Room room(String slug) throws Problem { return room(send("GET", "/rooms/" + part(slug), null)); }

    private static HostedCore.Room room(JSONObject o) throws Problem {
        try { return new HostedCore.Room(o); } catch (JSONException e) { throw noAnswer(200, 0); }
    }

    // ── Posts ──────────────────────────────────────────────────────────

    /** The newest posts when {@code after} is below zero, else what changed since then; {@code wait}: how many seconds the server may hold the answer while nothing is new. */
    HostedCore.Answer messages(String slug, long after, int wait, Call call) throws Problem {
        String q = after < 0 ? "?limit=" + HostedCore.PAGE : "?after=" + after + "&wait=" + wait;
        return answer(send("GET", "/rooms/" + part(slug) + "/messages" + q, null, true, after < 0 || wait == 0 ? READ_MS : WAIT_MS, call));
    }

    /** The newest one this person may see, for the line on the Rooms page. */
    HostedCore.Answer newest(String slug) throws Problem { return answer(send("GET", "/rooms/" + part(slug) + "/messages?limit=1", null)); }

    /** {@code before}: the time of the oldest post on the screen. */
    HostedCore.Answer older(String slug, String before) throws Problem {
        return answer(send("GET", "/rooms/" + part(slug) + "/messages?before=" + part(before) + "&limit=" + HostedCore.PAGE, null));
    }

    private static HostedCore.Answer answer(JSONObject o) throws Problem {
        try { return new HostedCore.Answer(o); } catch (JSONException e) { throw noAnswer(200, 0); }
    }

    /** Always as a person: the answers of the model on this phone have no way in here. Answers the stored post. {@code member}: this person in this room. */
    HostedCore.Message post(String slug, String text, String once, String replyTo, String member) throws Problem {
        JSONObject o = send("POST", "/messages", body("room", slug, "body", text, "client_message_id", once, "as_owner", true, "reply_to", replyTo == null ? null : body("id", replyTo)));
        // Private rooms on this server say it with a 200.
        if (o.optBoolean("filtered", false)) throw new Problem(422, "filtered", "", o, 0);
        try {
            HostedCore.Message m = HostedCore.Message.sent(o, member);
            if (m.id.isEmpty()) throw noAnswer(200, 0);
            return m;
        } catch (JSONException e) { throw noAnswer(200, 0); }
    }

    void deleteMessage(String slug, String id) throws Problem { send("DELETE", "/rooms/" + part(slug) + "/messages/" + part(id), null); }

    // ── Members ────────────────────────────────────────────────────────

    /** {@code after}: {@code next} of the page before; empty for the first one. */
    HostedCore.Members members(String slug, String after) throws Problem {
        JSONObject o = send("GET", "/rooms/" + part(slug) + "/members?limit=50" + (after.isEmpty() ? "" : "&after=" + part(after)), null);
        try { return new HostedCore.Members(o); } catch (JSONException e) { throw noAnswer(200, 0); }
    }

    HostedCore.Member member(String slug, String id) throws Problem { return new HostedCore.Member(send("GET", "/rooms/" + part(slug) + "/members/" + part(id), null)); }

    /** The posts stay under the name. */
    void leave(String slug) throws Problem { send("DELETE", "/rooms/" + part(slug) + "/members/me", null); }

    // ── From the team ──────────────────────────────────────────────────

    /** {@code before}: the time of the oldest one here; empty for the newest. */
    HostedCore.Notices notices(String before) throws Problem {
        JSONObject o = send("GET", "/notices?limit=50" + (before.isEmpty() ? "" : "&before=" + part(before)), null);
        try { return new HostedCore.Notices(o); } catch (JSONException e) { throw noAnswer(200, 0); }
    }

    void readNotices(String until) throws Problem { send("PUT", "/notices/read", body("until", until)); }

    /** Goes only to the moderators. */
    HostedCore.Notice answerNotice(String id, String text, String once) throws Problem {
        JSONObject o = send("POST", "/notices/" + part(id) + "/answers", body("body", text, "client_message_id", once));
        try { return new HostedCore.Notice(o); } catch (JSONException e) { throw noAnswer(200, 0); }
    }

    // ── Safety ─────────────────────────────────────────────────────────

    /** About a message or, without one, about a member. Answers the receipt. */
    String report(String slug, String message, String member, String reason, String note) throws Problem {
        return HostedCore.text(send("POST", "/reports", body("room", slug, "message", message, "member", message == null ? member : null,
                "reason", reason, "note", note == null || note.trim().isEmpty() ? null : note.trim())), "receipt");
    }

    JSONArray reports() throws Problem {
        JSONArray a = send("GET", "/reports", null).optJSONArray("reports");
        if (a == null) throw noAnswer(200, 0);
        return a;
    }

    void block(String slug, String member, boolean on) throws Problem {
        send(on ? "PUT" : "DELETE", "/rooms/" + part(slug) + "/blocks/" + part(member), null);
    }

    /** From the list in the account, also after leaving the room they were met in. */
    void unblock(String member) throws Problem { send("DELETE", "/blocks/" + part(member), null); }

    // ── The connection ─────────────────────────────────────────────────

    private static JSONObject body(Object... pairs) {
        JSONObject o = new JSONObject();
        try {
            for (int i = 0; i < pairs.length; i += 2) if (pairs[i + 1] != null) o.put((String) pairs[i], pairs[i + 1]);
        } catch (JSONException e) {
            throw new IllegalStateException(e);   // only names, texts and yes or no
        }
        return o;
    }

    private static String part(String s) {
        try { return URLEncoder.encode(s == null ? "" : s, "UTF-8"); } catch (IOException e) { throw new IllegalStateException(e); }
    }

    private JSONObject send(String method, String path, JSONObject body) throws Problem { return send(method, path, body, true, READ_MS, null); }

    private JSONObject send(String method, String path, JSONObject body, boolean signed, int readMs, Call call) throws Problem {
        HttpURLConnection c = null;
        try {
            c = open(method, path, signed, readMs);
            if (call != null) call.begin(c);
            // Android sends no PUT without a body.
            if (body != null || method.equals("PUT")) {
                byte[] b = body == null ? new byte[]{'{', '}'} : body.toString().getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream out = c.getOutputStream()) { out.write(b); }
            }
            int status = c.getResponseCode();
            String words = text(c, status);
            if (status < 200 || status > 299) throw refusal(status, words, c);
            try {
                return new JSONObject(words);
            } catch (JSONException e) {
                throw noAnswer(status, 0);
            }
        } catch (IOException e) {
            throw new Problem(0, Problem.OFFLINE, "", null, 0);
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private HttpURLConnection open(String method, String path, boolean signed, int readMs) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(base + "/api/v1" + path).openConnection();
        c.setInstanceFollowRedirects(false);   // the key goes to our server and nowhere else
        c.setConnectTimeout(CONNECT_MS);
        c.setReadTimeout(readMs);
        c.setUseCaches(false);
        c.setRequestProperty("User-Agent", "LocalFrontier");   // Android's own names the phone model
        c.setRequestProperty("X-LF-App", app);
        c.setRequestProperty("Accept", "application/json");
        c.setRequestProperty("Accept-Encoding", "gzip");
        if (signed && key != null) c.setRequestProperty("X-API-Key", key);
        method(c, method);
        return c;
    }

    /** Android knows PATCH. The computer's Java does not, so the tests set it in their own way. */
    void method(HttpURLConnection c, String method) throws IOException { c.setRequestMethod(method); }

    private static final class Counted extends InputStream {
        private final InputStream in;
        long count;

        Counted(InputStream in) { this.in = in; }

        @Override public int read() throws IOException {
            int b = in.read();
            if (b >= 0) count++;
            return b;
        }

        @Override public int read(byte[] b, int off, int len) throws IOException {
            int n = in.read(b, off, len);
            if (n > 0) count += n;
            return n;
        }

        @Override public void close() throws IOException { in.close(); }
    }

    /** The whole answer, or an error when it is shorter than announced or longer than anything the server sends. */
    private static String text(HttpURLConnection c, int status) throws IOException {
        InputStream from = status >= 400 ? c.getErrorStream() : c.getInputStream();
        if (from == null) return "";
        Counted raw = new Counted(from);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (InputStream in = "gzip".equalsIgnoreCase(c.getContentEncoding()) ? new GZIPInputStream(raw) : raw) {
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) {
                out.write(buf, 0, n);
                if (out.size() > MAX_BYTES) throw new IOException("too long");
            }
        }
        long length = c.getContentLengthLong();
        if (length >= 0 && raw.count != length) throw new IOException("unfinished");
        return out.toString("UTF-8");
    }

    private static Problem refusal(int status, String words, HttpURLConnection c) {
        int wait = c.getHeaderFieldInt("Retry-After", 0);
        try {
            JSONObject o = new JSONObject(words);
            // Only in the server's own words: a proxy's bare 404 must not close a room. Our server's code is a word. The host
            // in front of it answers {"error": {"code": "404", ...}} when our server is not there: that is no answer of ours.
            String code = o.opt("error") instanceof String ? o.getString("error") : "", message = HostedCore.text(o, "message");
            if (!code.isEmpty()) return new Problem(status, code, message, o, wait);
        } catch (JSONException ignored) {
        }
        return noAnswer(status, wait);
    }

    private static Problem noAnswer(int status, int wait) { return new Problem(status, Problem.ANSWER, "", null, wait); }
}
