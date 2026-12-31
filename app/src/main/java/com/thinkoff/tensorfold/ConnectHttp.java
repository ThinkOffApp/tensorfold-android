package com.thinkoff.tensorfold;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * TensorFold Connect's HTTP/1.1, no Android parts (tests/ConnectHttpTest.java): one request per connection, a
 * Content-Length body, JSON answers and server-sent events for a streamed reply.
 */
final class ConnectHttp {
    private ConnectHttp() {}

    static final int MAX_HEAD = 16 * 1024, MAX_BODY = 1 << 20;

    static final class Request {
        final String method, path;
        final Map<String, String> headers;   // names lowercased
        final byte[] body;

        Request(String method, String path, Map<String, String> headers, byte[] body) {
            this.method = method;
            this.path = path;
            this.headers = headers;
            this.body = body;
        }

        String bodyText() { return new String(body, StandardCharsets.UTF_8); }

        /** The token after "Bearer ", or null. */
        String bearer() {
            String auth = headers.get("authorization");
            if (auth == null) return null;
            auth = auth.trim();
            if (auth.length() < 7 || !auth.substring(0, 7).equalsIgnoreCase("bearer ")) return null;
            String t = auth.substring(7).trim();
            return t.isEmpty() ? null : t;
        }
    }

    static final class BadRequest extends IOException {
        final int status;
        BadRequest(int status, String message) {
            super(message);
            this.status = status;
        }
    }

    static Request read(InputStream in) throws IOException {
        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int matched = 0;
        while (matched < 4) {
            int b = in.read();
            if (b < 0) throw new BadRequest(400, "incomplete request");
            head.write(b);
            if (head.size() > MAX_HEAD) throw new BadRequest(431, "headers too large");
            matched = (b == (matched % 2 == 0 ? '\r' : '\n')) ? matched + 1 : (b == '\r' ? 1 : 0);
        }
        String[] lines = head.toString("UTF-8").split("\r\n");
        String[] first = lines.length == 0 ? new String[0] : lines[0].split(" ");   // "\r\n\r\n" alone, as port scanners send
        if (first.length < 2) throw new BadRequest(400, "bad request line");
        Map<String, String> headers = new HashMap<>();
        for (int i = 1; i < lines.length; i++) {
            int c = lines[i].indexOf(':');
            if (c > 0) headers.put(lines[i].substring(0, c).trim().toLowerCase(Locale.ROOT), lines[i].substring(c + 1).trim());
        }
        String te = headers.get("transfer-encoding");
        if (te != null && te.toLowerCase(Locale.ROOT).contains("chunked")) throw new BadRequest(411, "chunked bodies are not supported");
        int length;
        try {
            length = Integer.parseInt(headers.getOrDefault("content-length", "0"));
        } catch (NumberFormatException e) {
            throw new BadRequest(400, "bad Content-Length");
        }
        if (length < 0) throw new BadRequest(400, "bad Content-Length");
        if (length > MAX_BODY) throw new BadRequest(413, "body too large");
        byte[] body = new byte[length];
        int got = 0;
        while (got < length) {
            int n = in.read(body, got, length - got);
            if (n < 0) throw new BadRequest(400, "incomplete body");
            got += n;
        }
        String path = first[1];
        int q = path.indexOf('?');
        if (q >= 0) path = path.substring(0, q);
        return new Request(first[0].toUpperCase(Locale.ROOT), path, headers, body);
    }

    static byte[] response(int status, String json) {
        return response(status, json, "");
    }

    private static byte[] response(int status, String json, String extraHeaders) {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 " + status + " " + reason(status) + "\r\nContent-Type: application/json\r\nContent-Length: "
                + body.length + "\r\n" + extraHeaders + "Connection: close\r\n\r\n";
        byte[] h = head.getBytes(StandardCharsets.UTF_8);
        byte[] out = new byte[h.length + body.length];
        System.arraycopy(h, 0, out, 0, h.length);
        System.arraycopy(body, 0, out, h.length, body.length);
        return out;
    }

    static byte[] error(int status, String type, String message) {
        return response(status, "{\"error\":{\"message\":" + quote(message) + ",\"type\":" + quote(type) + "}}");
    }

    private static String thermalErrorBody() {
        return "{\"error\":{\"message\":\"Service temporarily unavailable: the phone is too hot. Try again when it has cooled down.\","
                + "\"type\":\"server_error\",\"code\":\"thermal_throttle\"}}";
    }

    static byte[] thermalError() {
        return response(503, thermalErrorBody(), "Retry-After: 60\r\n");
    }

    /** Commit HTTP 200 only after admission. Once a stream starts, failures must stay in the event stream. */
    static final class StreamReply {
        private final java.io.OutputStream out;
        private boolean started;
        StreamReply(java.io.OutputStream out) { this.out = out; }
        synchronized void start() throws IOException {
            if (started) return;
            out.write(STREAM_HEAD);
            started = true;
        }
        synchronized void comment(byte[] bytes) throws IOException {
            start();
            out.write(bytes);
            out.flush();
        }
        void fail(String message) throws IOException { fail(503, "server_error", message); }
        /** The status can be told only while nothing is written yet. After that the event has the type. */
        synchronized void fail(int status, String type, String message) throws IOException {
            if (!started) {
                out.write(error(status, type, message));
                return;
            }
            out.write(event("{\"error\":{\"message\":" + quote(message) + ",\"type\":" + quote(type) + "}}"));
            out.write(DONE);
        }
        synchronized void failThermal() throws IOException {
            if (!started) out.write(thermalError());
            else {
                out.write(event(thermalErrorBody()));
                out.write(DONE);
            }
        }
    }

    /** Sole writer while a tool reply is buffered, even before the first token. */
    static final class Heartbeat extends Thread {
        private static final byte[] WAITING = ": waiting\n\n".getBytes(StandardCharsets.UTF_8);
        private final CountDownLatch done = new CountDownLatch(1);
        private final StreamReply reply;
        private final Runnable disconnect;

        Heartbeat(StreamReply reply, Runnable disconnect) {
            super("tf-connect-heartbeat");
            this.reply = reply;
            this.disconnect = disconnect;
            setDaemon(true);
        }

        @Override public void run() {
            try {
                while (!done.await(1, TimeUnit.SECONDS)) {
                    reply.start();
                    reply.out.write(WAITING);
                    reply.out.flush();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (IOException e) {
                synchronized (done) {
                    if (done.getCount() != 0) disconnect.run();
                }
            }
        }

        // Never wait for socket I/O under the engine lock. A late failure must not stop the next run.
        void finish() {
            synchronized (done) { done.countDown(); }
        }

        void awaitWriter() throws IOException {
            try {
                join(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("Interrupted waiting for the stream", e);
            }
            if (isAlive()) throw new IOException("Stream write stalled");
        }
    }

    static final byte[] STREAM_HEAD = ("HTTP/1.1 200 OK\r\nContent-Type: text/event-stream\r\nCache-Control: no-cache\r\n"
            + "Connection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8);
    static final byte[] DONE = "data: [DONE]\n\n".getBytes(StandardCharsets.UTF_8);

    static byte[] event(String json) { return ("data: " + json + "\n\n").getBytes(StandardCharsets.UTF_8); }

    /** Why the server could not open its port, for the notification and Settings. */
    static String startProblem(Exception e, int port) {
        return e instanceof java.net.BindException ? "Port " + port + " is used by another app" : "The server could not start";
    }

    /** The reply length a request asks for, within 1 and most. A null is the same as leaving it out, as in OpenAI's API. */
    static int replyTokens(org.json.JSONObject body, int usual, int most) throws org.json.JSONException {
        int asked = !body.isNull("max_completion_tokens") ? body.getInt("max_completion_tokens") : body.optInt("max_tokens", usual);
        return Math.max(1, Math.min(asked, most));
    }

    static String reason(int status) {
        switch (status) {
            case 200: return "OK";
            case 400: return "Bad Request";
            case 401: return "Unauthorized";
            case 404: return "Not Found";
            case 405: return "Method Not Allowed";
            case 411: return "Length Required";
            case 413: return "Payload Too Large";
            case 431: return "Request Header Fields Too Large";
            case 500: return "Internal Server Error";
            case 503: return "Service Unavailable";
            default: return "Error";
        }
    }

    /** A JSON string literal. */
    static String quote(String s) {
        StringBuilder b = new StringBuilder(s.length() + 2).append('"');
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            switch (ch) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (ch < 0x20) b.append(String.format(Locale.ROOT, "\\u%04x", (int) ch));
                    else b.append(ch);
            }
        }
        return b.append('"').toString();
    }

    /**
     * Callers on this phone or its own network only: loopback, private IPv4 (10/8, 172.16/12, 192.168/16), link-local,
     * and IPv6 unique-local (fc00::/7). Anything else, including carrier-grade NAT (100.64/10), is refused.
     */
    static boolean isLocalNetwork(java.net.InetAddress a) {
        if (a == null) return false;
        if (a.isLoopbackAddress() || a.isLinkLocalAddress() || a.isSiteLocalAddress()) return true;
        byte[] b = a.getAddress();
        return b.length == 16 && (b[0] & 0xfe) == 0xfc;
    }

    /**
     * A Tailscale address: IPv4 100.64.0.0/10 or IPv6 fd7a:115c:a1e0::/48. Mobile carriers use 100.64/10 too, so this alone
     * proves nothing: Server mode also checks that the connection arrived on this phone's own Tailscale address.
     */
    static boolean isTailscale(java.net.InetAddress a) {
        if (a == null) return false;
        byte[] b = a.getAddress();
        if (b.length == 4) return (b[0] & 0xff) == 100 && (b[1] & 0xc0) == 64;
        return b.length == 16 && (b[0] & 0xff) == 0xfd && (b[1] & 0xff) == 0x7a && (b[2] & 0xff) == 0x11
                && (b[3] & 0xff) == 0x5c && (b[4] & 0xff) == 0xa1 && (b[5] & 0xff) == 0xe0;
    }

    /** Compares two keys in time that does not depend on where they differ. */
    static boolean sameKey(String a, String b) {
        if (a == null || b == null) return false;
        byte[] x = a.getBytes(StandardCharsets.UTF_8), y = b.getBytes(StandardCharsets.UTF_8);
        if (x.length != y.length) return false;
        int diff = 0;
        for (int i = 0; i < x.length; i++) diff |= x[i] ^ y[i];
        return diff == 0;
    }
}
