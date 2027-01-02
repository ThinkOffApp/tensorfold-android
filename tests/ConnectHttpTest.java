package com.thinkoff.tensorfold;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.nio.charset.StandardCharsets;

/** TensorFold Connect's HTTP: whole requests read, bad ones refused with the right status, keys compared exactly. */
public final class ConnectHttpTest {
    private static void check(boolean value, String what) {
        if (!value) throw new AssertionError(what);
    }
    private static ConnectHttp.Request read(String raw) throws Exception {
        return ConnectHttp.read(new ByteArrayInputStream(raw.getBytes(StandardCharsets.UTF_8)));
    }
    private static int status(String raw) throws Exception {
        try {
            read(raw);
            return 0;
        } catch (ConnectHttp.BadRequest e) {
            return e.status;
        }
    }
    private static void heartbeat() throws Exception {
        CountDownLatch comments = new CountDownLatch(2);
        AtomicInteger stops = new AtomicInteger();
        ByteArrayOutputStream bytes = new ByteArrayOutputStream() {
            @Override public void flush() { comments.countDown(); }
        };
        ConnectHttp.StreamReply reply = new ConnectHttp.StreamReply(bytes);
        ConnectHttp.Heartbeat live = new ConnectHttp.Heartbeat(reply, stops::incrementAndGet);
        live.start();
        check(comments.await(5, TimeUnit.SECONDS), "heartbeats before any model output");
        live.finish();
        live.awaitWriter();
        reply.start();
        bytes.write(ConnectHttp.DONE);
        String wire = bytes.toString("UTF-8");
        check(wire.indexOf("HTTP/1.1", 1) == -1 && wire.contains(": waiting\n\n: waiting\n\n")
                && wire.endsWith("data: [DONE]\n\n") && stops.get() == 0, "one stream, no late writes");

        for (boolean late : new boolean[]{false, true}) {
            CountDownLatch writing = new CountDownLatch(1), release = new CountDownLatch(1);
            ByteArrayOutputStream broken = new ByteArrayOutputStream() {
                @Override public void flush() throws IOException {
                    writing.countDown();
                    try {
                        if (!release.await(4, TimeUnit.SECONDS)) throw new AssertionError("write timeout");
                    } catch (InterruptedException e) { throw new AssertionError(e); }
                    throw new IOException("client closed");
                }
            };
            stops.set(0);
            ConnectHttp.Heartbeat beat = new ConnectHttp.Heartbeat(new ConnectHttp.StreamReply(broken), stops::incrementAndGet);
            beat.start();
            check(writing.await(4, TimeUnit.SECONDS), "write began");
            if (late) beat.finish(); // the engine is free for another request before the write fails
            release.countDown();
            beat.awaitWriter();
            beat.finish();
            check(stops.get() == (late ? 0 : 1), "disconnect stops only its own generation");
        }
    }

    public static void main(String[] args) throws Exception {
        String body = "{\"messages\":[{\"role\":\"user\",\"content\":\"hi\"}]}";
        ConnectHttp.Request r = read("POST /v1/chat/completions?x=1 HTTP/1.1\r\nHost: x\r\nAuthorization: Bearer lfc_abc\r\n"
                + "Content-Length: " + body.length() + "\r\n\r\n" + body);
        check(r.method.equals("POST") && r.path.equals("/v1/chat/completions"), "request line");
        check(r.bodyText().equals(body), "body");
        check("lfc_abc".equals(r.bearer()), "bearer");
        check(read("GET / HTTP/1.1\r\nauthorization: bearer k2\r\n\r\n").bearer().equals("k2"), "bearer any case");
        check(read("GET / HTTP/1.1\r\n\r\n").bearer() == null, "no auth");
        check(status("\r\n\r\n") == 400 && status("\r\n\r\nGET / HTTP/1.1\r\n\r\n") == 400, "an empty request, as port scanners send");
        check(status("POST / HTTP/1.1\r\nTransfer-Encoding: chunked\r\n\r\n") == 411, "chunked refused");
        check(status("POST / HTTP/1.1\r\nContent-Length: 99999999\r\n\r\n") == 413, "too large");
        check(status("POST / HTTP/1.1\r\nContent-Length: 10\r\n\r\nabc") == 400, "short body");
        check(status("GET / HTTP/1.1\r\n") == 400, "cut-off head");
        check(ConnectHttp.sameKey("lfc_a", "lfc_a") && !ConnectHttp.sameKey("lfc_a", "lfc_b")
                && !ConnectHttp.sameKey("lfc_a", "lfc_ab") && !ConnectHttp.sameKey(null, "x"), "key compare");
        check(ConnectHttp.quote("a\"b\\c\nd\u0001").equals("\"a\\\"b\\\\c\\nd\\u0001\""), "json quote");
        String err = new String(ConnectHttp.error(401, "authentication_error", "no"), StandardCharsets.UTF_8);
        check(err.startsWith("HTTP/1.1 401 Unauthorized\r\n") && err.endsWith("{\"error\":{\"message\":\"no\",\"type\":\"authentication_error\"}}"), "error body");
        for (String ok : new String[]{"127.0.0.1", "10.0.0.5", "192.168.1.20", "172.16.0.1", "172.31.255.1", "169.254.3.4",
                "::1", "fe80::1", "fd12:3456::1"}) {
            check(ConnectHttp.isLocalNetwork(java.net.InetAddress.getByName(ok)), "local " + ok);
        }
        for (String no : new String[]{"8.8.8.8", "172.32.0.1", "100.64.0.1", "2001:4860::8888", "1.1.1.1", "192.169.0.1"}) {
            check(!ConnectHttp.isLocalNetwork(java.net.InetAddress.getByName(no)), "not local " + no);
        }
        for (String ok : new String[]{"100.64.0.1", "100.101.102.103", "100.127.255.254", "fd7a:115c:a1e0::1", "fd7a:115c:a1e0:ab12::42"}) {
            check(ConnectHttp.isTailscale(java.net.InetAddress.getByName(ok)), "tailscale " + ok);
        }
        for (String no : new String[]{"100.63.255.255", "100.128.0.1", "192.168.1.5", "8.8.8.8", "fd7a:115c:a1e1::1", "fd00::1"}) {
            check(!ConnectHttp.isTailscale(java.net.InetAddress.getByName(no)), "not tailscale " + no);
        }
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        ConnectHttp.StreamReply busy = new ConnectHttp.StreamReply(bytes);
        busy.fail("busy");
        String refusal = bytes.toString("UTF-8");
        check(refusal.startsWith("HTTP/1.1 503 ") && !refusal.contains("text/event-stream"), "busy before stream");
        bytes.reset();
        ConnectHttp.StreamReply active = new ConnectHttp.StreamReply(bytes);
        active.start();
        active.start();
        active.fail("late error");
        String late = bytes.toString("UTF-8");
        check(late.startsWith("HTTP/1.1 200 ") && late.indexOf("HTTP/1.1", 1) == -1, "one status only");
        check(late.contains("late error") && late.contains("[DONE]"), "in-stream failure terminates");
        // Two editions on one phone want the same port: the second is told so.
        try (java.net.ServerSocket first = new java.net.ServerSocket(0); java.net.ServerSocket second = new java.net.ServerSocket()) {
            Exception taken = null;
            try { second.bind(new java.net.InetSocketAddress(first.getLocalPort())); } catch (java.io.IOException e) { taken = e; }
            check(taken != null && ConnectHttp.startProblem(taken, 8765).equals("Port 8765 is used by another app"), "port taken: " + taken);
        }
        check(ConnectHttp.startProblem(new java.io.IOException("x"), 8765).equals("The server could not start"), "another failure");
        heartbeat();
        metrics();
        System.out.println("ConnectHttpTest OK");
    }

    private static void metrics() throws Exception {
        int[] calls = {0};
        for (String target : new String[]{"/metrics", "/metrics?foo=bar&format=prometheus", "/metrics?"}) {
            ConnectHttp.Request r = read("get " + target + " HTTP/1.1\r\nHost: x\r\n\r\n");
            check("GET".equals(r.method) && "/metrics".equals(r.path), "metrics request line: " + target);
            String raw = new String(ConnectHttp.metricsResponse(r.method, () -> {
                calls[0]++;
                return new ConnectHttp.MetricsSnapshot(
                        "qwen4-35b-a3b", "localfrontier-android", true, 1, 1, 2,
                        4, 1, 3, 250, 16.456, 12.3, 2_000_000_000L, 0);
            }), StandardCharsets.UTF_8);
            int split = raw.indexOf("\r\n\r\n");
            String head = raw.substring(0, split), body = raw.substring(split + 4);
            check(head.startsWith("HTTP/1.1 200 OK\r\n"), "metrics 200");
            check(head.contains("Content-Type: text/plain; version=0.0.4; charset=utf-8\r\n"), "metrics content-type");
            check(head.contains("Cache-Control: no-store\r\n"), "metrics cache-control");
            check(head.contains("X-Content-Type-Options: nosniff\r\n"), "metrics nosniff");
            check(head.contains("Content-Length: " + body.getBytes(StandardCharsets.UTF_8).length + "\r\n"), "metrics length");
            check(body.endsWith("\n"), "metrics trailing newline");
            check(body.contains("tensorfold:up 1\n") && body.contains("tensorfold:model_loaded 1\n"), "up/loaded");
            check(body.contains("tensorfold:model_info{model=\"qwen4-35b-a3b\",backend=\"localfrontier-android\"} 1\n"), "model_info");
            check(body.contains("tensorfold:lanes 1\n") && body.contains("tensorfold:requests_running 1\n")
                    && body.contains("tensorfold:requests_waiting 2\n"), "slots");
            check(body.contains("tensorfold:requests_total{outcome=\"ok\"} 4\n")
                    && body.contains("tensorfold:requests_total{outcome=\"error\"} 1\n")
                    && body.contains("tensorfold:requests_total{outcome=\"cancelled\"} 3\n"), "outcomes");
            check(body.contains("tensorfold:generation_tokens_total 250\n"), "generation tokens");
            check(!body.contains("prompt_tokens_total") && !body.contains("prompt_tokens_cached_total")
                    && !body.contains("last_prefill_tokens_per_second") && !body.contains("device_memory_bytes"),
                    "honest omissions on origin/main");
            check(body.contains("tensorfold:last_decode_tokens_per_second 16.46\n"), "last decode tps");
            check(body.contains("tensorfold:uptime_seconds 12.30\n"), "uptime");
            check(body.contains("tensorfold:memory_available_bytes 2000000000\n"), "avail mem");
            check(body.contains("tensorfold:thermal_state 0\n"), "thermal 0");
        }
        check(calls[0] == 3, "metrics supplier called 3 times");

        for (String method : new String[]{"POST", "PUT", "DELETE", "PATCH", "OPTIONS", "HEAD"}) {
            String raw = new String(ConnectHttp.metricsResponse(method, () -> {
                calls[0]++;
                throw new AssertionError("supplier must not run for " + method);
            }), StandardCharsets.UTF_8);
            check(raw.startsWith("HTTP/1.1 405 Method Not Allowed\r\n") && raw.contains("Allow: GET\r\n"), method + " -> 405");
        }
        check(calls[0] == 3, "supplier skipped on non-GET");

        for (String bad : new String[]{"/metrics/", "/metrics/foo", "/METRICS", "//metrics", "/./metrics",
                "/metrics/../v1/models", "/metrics;v=1", "/metrics#frag", "/%6metrics"}) {
            check(!"/metrics".equals(read("GET " + bad + " HTTP/1.1\r\nHost: x\r\n\r\n").path), "adversarial path: " + bad);
        }

        String evil = "m\"\\x\r\n# HELP fake\t\u0001é";
        check("m\\\"\\\\x\\n# HELP fake  é".equals(ConnectHttp.escapePromLabel(evil)), "label escape");
        String escaped = new String(ConnectHttp.metricsResponse("GET", () -> new ConnectHttp.MetricsSnapshot(
                evil, "localfrontier-android", false, -1, -2, -3, -4, -5, -6, -7,
                Double.NaN, Double.NEGATIVE_INFINITY, -1L, -1)), StandardCharsets.UTF_8);
        int split = escaped.indexOf("\r\n\r\n");
        String head = escaped.substring(0, split), body = escaped.substring(split + 4);
        int utf8Len = body.getBytes(StandardCharsets.UTF_8).length;
        check(head.contains("Content-Length: " + utf8Len + "\r\n") && utf8Len != body.length(), "utf8 content-length");
        check(body.contains("tensorfold:model_info{model=\"m\\\"\\\\x\\n# HELP fake  é\",backend=\"localfrontier-android\"} 1\n"), "escaped model");
        check(!body.contains("\n# HELP fake") && !body.contains("NaN") && !body.contains("Inf"), "no injection or NaN/Inf");
        check(body.contains("tensorfold:model_loaded 0\n") && body.contains("tensorfold:lanes 0\n")
                && body.contains("tensorfold:requests_running 0\n") && body.contains("tensorfold:requests_waiting 0\n")
                && body.contains("tensorfold:requests_total{outcome=\"ok\"} 0\n")
                && body.contains("tensorfold:generation_tokens_total 0\n")
                && body.contains("tensorfold:uptime_seconds 0.00\n"), "clamped negatives");
        check(!body.contains("last_decode_tokens_per_second") && !body.contains("memory_available_bytes")
                && !body.contains("thermal_state"), "omit unavailable gauges");

        ConnectHttp.Metrics m = new ConnectHttp.Metrics();
        m.recordOk();
        m.recordError();
        m.recordCancelled();
        m.addGenerationTokens(-10);
        m.addGenerationTokens(42);
        m.recordDecodeTps(Double.POSITIVE_INFINITY);
        m.recordDecodeTps(Double.NaN);
        m.recordDecodeTps(15.5);
        ConnectHttp.MetricsSnapshot snap = m.snapshot(null, false, 0, 0, -1L, -1);
        check(snap.requestsOk == 1 && snap.requestsError == 1 && snap.requestsCancelled == 1
                && snap.generationTokensTotal == 42 && snap.lastDecodeTokensPerSecond == 15.5
                && snap.uptimeSeconds >= 0 && !ConnectHttp.renderPrometheus(snap).contains("model_info"), "metrics counters");
    }
}
