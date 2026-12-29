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
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;

/**
 * Direct HTTPS calls from the phone to Microsoft Identity Platform & Microsoft Graph v1.0 (read-only).
 * Never uses any intermediate server.
 */
final class OutlookGraph {
    private OutlookGraph() {}

    static final class Unauthorized extends IOException {
        Unauthorized() { super("unauthorized"); }
    }

    static final class TokenResponse {
        final String accessToken;
        final String refreshToken;
        final int expiresIn;

        TokenResponse(String accessToken, String refreshToken, int expiresIn) {
            this.accessToken = accessToken;
            this.refreshToken = refreshToken;
            this.expiresIn = expiresIn;
        }
    }

    static TokenResponse exchangeCode(String code, String clientId, String codeVerifier) throws IOException {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("client_id", clientId.trim());
        f.put("grant_type", "authorization_code");
        f.put("code", code);
        f.put("redirect_uri", OutlookCore.REDIRECT_URI);
        f.put("code_verifier", codeVerifier);
        f.put("scope", OutlookCore.SCOPE);
        return postToken(f);
    }

    static TokenResponse refreshToken(String refreshToken, String clientId) throws IOException {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("client_id", clientId.trim());
        f.put("grant_type", "refresh_token");
        f.put("refresh_token", refreshToken);
        f.put("scope", OutlookCore.SCOPE);
        return postToken(f);
    }

    private static TokenResponse postToken(Map<String, String> fields) throws IOException {
        StringBuilder body = new StringBuilder();
        for (Map.Entry<String, String> e : fields.entrySet()) {
            if (body.length() > 0) body.append('&');
            body.append(OutlookCore.urlEncode(e.getKey())).append('=').append(OutlookCore.urlEncode(e.getValue()));
        }
        HttpURLConnection conn = (HttpURLConnection) new URL(OutlookCore.TOKEN).openConnection();
        conn.setRequestMethod("POST");
        conn.setConnectTimeout(15_000);
        conn.setReadTimeout(15_000);
        conn.setDoOutput(true);
        conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
        byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        try (OutputStream os = conn.getOutputStream()) {
            os.write(bytes);
        }
        int code = conn.getResponseCode();
        String resp = readAll(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
        conn.disconnect();
        if (code == 401 || code == 400) throw new Unauthorized();
        if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
        try {
            JSONObject obj = new JSONObject(resp);
            String access = obj.optString("access_token", "");
            if (access.isEmpty()) throw new IOException("missing access_token");
            String refresh = obj.optString("refresh_token", "");
            int exp = obj.optInt("expires_in", 3600);
            return new TokenResponse(access, refresh.isEmpty() ? null : refresh, exp);
        } catch (JSONException e) {
            throw new IOException("bad token json", e);
        }
    }

    static String profileEmail(String accessToken) throws IOException {
        JSONObject obj = getJson(OutlookCore.GRAPH + "/me?$select=mail,userPrincipalName", accessToken, null);
        String mail = text(obj, "mail", "");
        String upn = text(obj, "userPrincipalName", "");
        return !mail.isEmpty() ? mail : (!upn.isEmpty() ? upn : "Microsoft account");
    }

    static List<OutlookCore.Summary> search(String accessToken, String query) throws IOException {
        String q = OutlookCore.query(query);
        String url;
        Map<String, String> headers = null;
        if (q.isEmpty()) {
            url = OutlookCore.GRAPH + "/me/messages?$top=" + OutlookCore.MAX_SEARCH_RESULTS
                    + "&$orderby=receivedDateTime%20desc&$select=id,subject,from,receivedDateTime,bodyPreview";
        } else {
            String escaped = q.replace("\"", "");
            url = OutlookCore.GRAPH + "/me/messages?$search=" + OutlookCore.urlEncode("\"" + escaped + "\"")
                    + "&$top=" + OutlookCore.MAX_SEARCH_RESULTS
                    + "&$select=id,subject,from,receivedDateTime,bodyPreview";
            headers = new LinkedHashMap<>();
            headers.put("ConsistencyLevel", "eventual");
        }
        JSONObject obj = getJson(url, accessToken, headers);
        JSONArray list = obj.optJSONArray("value");
        List<OutlookCore.Summary> out = new ArrayList<>();
        if (list == null) return out;
        for (int i = 0; i < list.length(); i++) {
            JSONObject m = list.optJSONObject(i);
            if (m == null) continue;
            String id = m.optString("id", "");
            if (id.isEmpty()) continue;
            String subject = OutlookCore.compact(text(m, "subject", "(no subject)"), 140);
            String from = formatRecipient(m.optJSONObject("from"));
            String date = OutlookCore.localTime(text(m, "receivedDateTime", ""), TimeZone.getDefault());
            String snippet = OutlookCore.compact(text(m, "bodyPreview", ""), 180);
            out.add(new OutlookCore.Summary(id, from, subject, date, snippet));
        }
        return out;
    }

    static OutlookCore.Detail read(String accessToken, String id) throws IOException {
        String url = OutlookCore.GRAPH + "/me/messages/" + OutlookCore.urlEncode(id)
                + "?$select=id,subject,from,toRecipients,receivedDateTime,body";
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Prefer", "outlook.body-content-type=\"text\"");
        JSONObject m = getJson(url, accessToken, headers);
        String subject = OutlookCore.compact(text(m, "subject", "(no subject)"), 200);
        String from = formatRecipient(m.optJSONObject("from"));
        StringBuilder to = new StringBuilder();
        JSONArray toArr = m.optJSONArray("toRecipients");
        if (toArr != null) {
            for (int i = 0; i < toArr.length(); i++) {
                String r = formatRecipient(toArr.optJSONObject(i));
                if (!r.isEmpty()) {
                    if (to.length() > 0) to.append(", ");
                    to.append(r);
                }
            }
        }
        String date = OutlookCore.localTime(text(m, "receivedDateTime", ""), TimeZone.getDefault());
        JSONObject bodyObj = m.optJSONObject("body");
        String rawBody = bodyObj == null ? "" : text(bodyObj, "content", "");
        String ct = bodyObj == null ? "text" : text(bodyObj, "contentType", "text").toLowerCase(Locale.ROOT);
        String plain = "html".equals(ct) ? OutlookCore.stripHtml(rawBody) : rawBody;
        String body = OutlookCore.compactMultiline(plain, OutlookCore.MAX_BODY_CHARS);
        return new OutlookCore.Detail(m.optString("id", id), from, to.toString(), subject, date, body);
    }

    static List<OutlookCore.CalendarEvent> calendar(String accessToken, int days) throws IOException {
        long nowMs = System.currentTimeMillis();
        long endMs = nowMs + days * 86_400_000L;
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        iso.setTimeZone(TimeZone.getTimeZone("UTC"));
        String url = OutlookCore.GRAPH + "/me/calendarView?startDateTime=" + OutlookCore.urlEncode(iso.format(new Date(nowMs)))
                + "&endDateTime=" + OutlookCore.urlEncode(iso.format(new Date(endMs)))
                + "&$top=" + OutlookCore.MAX_CALENDAR_EVENTS
                + "&$orderby=start/dateTime&$select=subject,start,end,location,isAllDay,organizer";
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Prefer", "outlook.timezone=\"UTC\"");
        JSONObject obj = getJson(url, accessToken, headers);
        JSONArray list = obj.optJSONArray("value");
        List<OutlookCore.CalendarEvent> out = new ArrayList<>();
        if (list == null) return out;
        for (int i = 0; i < list.length(); i++) {
            JSONObject e = list.optJSONObject(i);
            if (e == null) continue;
            String subject = OutlookCore.compact(text(e, "subject", "(no title)"), 140);
            JSONObject sObj = e.optJSONObject("start");
            JSONObject eObj = e.optJSONObject("end");
            JSONObject lObj = e.optJSONObject("location");
            String start = sObj == null ? "" : text(sObj, "dateTime", ""), end = eObj == null ? "" : text(eObj, "dateTime", "");
            String loc = OutlookCore.compact(lObj == null ? "" : text(lObj, "displayName", ""), 100);
            String org = formatRecipient(e.optJSONObject("organizer"));
            boolean allDay = e.optBoolean("isAllDay", false);
            // An all-day event is a date, the same in every time zone.
            start = allDay ? OutlookCore.formatIsoShort(start) : OutlookCore.localTime(start, TimeZone.getDefault());
            end = allDay ? OutlookCore.formatIsoShort(end) : OutlookCore.localTime(end, TimeZone.getDefault());
            out.add(new OutlookCore.CalendarEvent(subject, start, end, loc, org, allDay));
        }
        return out;
    }

    /** Android gives a JSON null as the word "null", and a missing subject may come as null or empty. */
    private static String text(JSONObject o, String key, String fallback) {
        String t = o.isNull(key) ? "" : o.optString(key, "").trim();
        return t.isEmpty() ? fallback : t;
    }

    private static String formatRecipient(JSONObject obj) {
        if (obj == null) return "";
        JSONObject ea = obj.optJSONObject("emailAddress");
        if (ea == null) return "";
        String name = text(ea, "name", "");
        String addr = text(ea, "address", "");
        if (!name.isEmpty() && !addr.isEmpty() && !name.equalsIgnoreCase(addr)) return name + " <" + addr + ">";
        return !addr.isEmpty() ? addr : name;
    }

    private static JSONObject getJson(String url, String accessToken, Map<String, String> extra) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestMethod("GET");
        conn.setConnectTimeout(15_000);
        conn.setReadTimeout(15_000);
        conn.setRequestProperty("Authorization", "Bearer " + accessToken);
        conn.setRequestProperty("Accept", "application/json");
        if (extra != null) {
            for (Map.Entry<String, String> e : extra.entrySet()) {
                conn.setRequestProperty(e.getKey(), e.getValue());
            }
        }
        int code = conn.getResponseCode();
        String body = readAll(code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream());
        conn.disconnect();
        if (code == 401) throw new Unauthorized();
        if (code == 403) throw new IOException("access denied");
        if (code == 429) throw new IOException("rate limited");
        if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
        try {
            return new JSONObject(body);
        } catch (JSONException e) {
            throw new IOException("bad json", e);
        }
    }

    private static String readAll(InputStream is) throws IOException {
        if (is == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        try (InputStream in = is) {
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        }
        return out.toString("UTF-8");
    }
}
