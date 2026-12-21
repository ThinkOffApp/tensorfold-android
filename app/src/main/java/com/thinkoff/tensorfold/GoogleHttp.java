package com.thinkoff.tensorfold;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * Authorised GETs for Google Calendar and Google Drive, straight from the phone to Google with the user's access
 * token (no server of ours in between). Runs off the main thread. Failures carry a GoogleText kind only, never the
 * address asked for (it holds the user's words).
 */
final class GoogleHttp {
    private GoogleHttp() {}

    /** A call that did not work: one of GoogleText's kinds (UNAUTHORIZED: the caller asks for a new token, once). */
    static final class Failure extends IOException {
        final int kind;

        Failure(int kind) {
            super("google kind " + kind);
            this.kind = kind;
        }
    }

    static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The answer as text; more than 4 MB is not an answer of these APIs. */
    static String get(String token, String url) throws Failure {
        ByteArrayOutputStream b = read(token, url, 4 << 20);
        if (b.size() > 4 << 20) throw new Failure(GoogleText.BAD);
        return new String(b.toByteArray(), StandardCharsets.UTF_8);
    }

    /** At most limit + 1 bytes, so the caller can tell a cut text from a whole one without downloading it all. */
    static ByteArrayOutputStream getCapped(String token, String url, int limit) throws Failure {
        return read(token, url, limit);
    }

    private static ByteArrayOutputStream read(String token, String url, int limit) throws Failure {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setRequestProperty("Authorization", "Bearer " + token);
            int kind = GoogleText.kindFor(c.getResponseCode());
            if (kind != GoogleText.OK) throw new Failure(kind);
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[16384];
                for (int r; b.size() <= limit && (r = in.read(buf, 0, Math.min(buf.length, limit + 1 - b.size()))) > 0; ) b.write(buf, 0, r);
            }
            return b;
        } catch (Failure f) {
            throw f;
        } catch (IOException | RuntimeException e) {
            throw new Failure(GoogleText.NETWORK);
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
