package com.thinkoff.tensorfold;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * The Gmail API calls, read-only, straight from the phone to Google with the user's access token (no server of
 * ours in between). Runs off the main thread. What the model sees is shaped by GmailCore.
 */
final class GmailMail {
    private GmailMail() {}

    /** The token was refused (expired or revoked): the caller asks for a new one, once. */
    static final class Unauthorized extends IOException {
        Unauthorized() { super("unauthorized"); }
    }

    static String profileEmail(String token) throws IOException {
        try {
            return new JSONObject(get(token, GmailCore.API + "/profile")).optString("emailAddress", "");
        } catch (org.json.JSONException e) {
            throw new IOException("bad response");
        }
    }

    static List<GmailCore.Summary> search(String token, String query) throws IOException {
        List<GmailCore.Summary> out = new ArrayList<>();
        try {
            JSONObject list = new JSONObject(get(token, GmailCore.API + "/messages?maxResults=" + GmailCore.MAX_RESULTS
                    + "&q=" + URLEncoder.encode(query, "UTF-8")));
            JSONArray ms = list.optJSONArray("messages");
            for (int i = 0; ms != null && i < ms.length() && i < GmailCore.MAX_RESULTS; i++) {
                String id = ms.getJSONObject(i).optString("id");
                JSONObject m = new JSONObject(get(token, GmailCore.API + "/messages/" + id
                        + "?format=metadata&metadataHeaders=From&metadataHeaders=Subject&metadataHeaders=Date"));
                JSONObject h = headers(m);
                out.add(new GmailCore.Summary(id, GmailCore.compact(h.optString("from"), 120),
                        GmailCore.compact(h.optString("subject", "(no subject)"), 160), h.optString("date"),
                        GmailCore.compact(GmailCore.unescapeHtml(m.optString("snippet")), 200)));
            }
        } catch (org.json.JSONException e) {
            throw new IOException("bad response");
        }
        return out;
    }

    static GmailCore.Detail read(String token, String id) throws IOException {
        return read(token, id, GmailCore.MAX_BODY_CHARS);
    }

    /** The email with up to `bodyLimit` characters of its body (the app reads whole bookings to find their dates). */
    static GmailCore.Detail read(String token, String id, int bodyLimit) throws IOException {
        try {
            JSONObject m = new JSONObject(get(token, GmailCore.API + "/messages/" + id + "?format=full"));
            JSONObject h = headers(m);
            String body = text(m.optJSONObject("payload"));
            if (body == null) body = GmailCore.unescapeHtml(m.optString("snippet"));
            return new GmailCore.Detail(m.optString("id", id), h.optString("from"), h.optString("to"),
                    h.optString("subject", "(no subject)"), h.optString("date"),
                    GmailCore.compactMultiline(body, bodyLimit));
        } catch (org.json.JSONException e) {
            throw new IOException("bad response");
        }
    }

    /** Ends the app's access at Google (Disconnect). Best effort. */
    static void revoke(String token) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(GmailCore.REVOKE).openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            try (OutputStream o = c.getOutputStream()) {
                o.write(("token=" + URLEncoder.encode(token, "UTF-8")).getBytes(StandardCharsets.UTF_8));
            }
            c.getResponseCode();
            c.disconnect();
        } catch (IOException ignored) {
        }
    }

    /** From, To, Subject and Date, by lower-case name. */
    private static JSONObject headers(JSONObject m) throws org.json.JSONException {
        JSONObject out = new JSONObject();
        JSONObject p = m.optJSONObject("payload");
        JSONArray hs = p == null ? null : p.optJSONArray("headers");
        for (int i = 0; hs != null && i < hs.length(); i++) {
            JSONObject h = hs.getJSONObject(i);
            String name = h.optString("name").toLowerCase(java.util.Locale.ROOT);
            if (!out.has(name)) out.put(name, h.optString("value"));
        }
        return out;
    }

    /** The mail's text: its text/plain part, else its text/html part as plain text, searched through the MIME tree. */
    private static String text(JSONObject part) {
        if (part == null) return null;
        String plain = find(part, "text/plain");
        if (plain != null) return GmailCore.looksLikeHtml(plain) ? GmailCore.stripHtml(plain) : GmailCore.unescapeHtml(plain);
        String html = find(part, "text/html");
        return html == null ? null : GmailCore.stripHtml(html);
    }

    private static String find(JSONObject part, String mime) {
        if (mime.equalsIgnoreCase(part.optString("mimeType"))) {
            JSONObject b = part.optJSONObject("body");
            String s = b == null ? null : GmailCore.decodeBody(b.optString("data"));
            if (s != null && !s.trim().isEmpty()) return s;
        }
        JSONArray parts = part.optJSONArray("parts");
        for (int i = 0; parts != null && i < parts.length(); i++) {
            String s = find(parts.optJSONObject(i), mime);
            if (s != null) return s;
        }
        return null;
    }

    private static String get(String token, String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        c.setRequestProperty("Authorization", "Bearer " + token);
        c.setRequestProperty("Accept", "application/json");
        try {
            int code = c.getResponseCode();
            if (code == 401 || code == 403) throw new Unauthorized();
            if (code / 100 != 2) throw new IOException("Gmail answered " + code);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                for (int r; (r = in.read(buf)) > 0; ) {
                    b.write(buf, 0, r);
                    if (b.size() > 4 << 20) throw new IOException("mail too large");
                }
                return b.toString("UTF-8");
            }
        } finally {
            c.disconnect();
        }
    }
}
