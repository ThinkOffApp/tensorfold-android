package com.thinkoff.tensorfold;

import java.io.IOException;
import java.net.URL;

public final class DownloadPolicyTest {
    interface Action { void run() throws IOException; }
    private static void refused(Action action) throws IOException {
        try { action.run(); } catch (IOException expected) { return; }
        throw new AssertionError("Expected refusal");
    }
    private static void wait(int want, int got) {
        if (want != got) throw new AssertionError("wait " + want + ", got " + got);
    }
    public static void main(String[] args) throws IOException {
        URL base = DownloadPolicy.https(null, "https://example.test/model/start");
        if (!DownloadPolicy.https(base, "../end").getPath().equals("/end")) throw new AssertionError();
        if (!DownloadPolicy.https(base, "//cdn.example.test/model").getHost().equals("cdn.example.test")) throw new AssertionError();
        refused(() -> DownloadPolicy.https(base, "http://cdn.example.test/file"));
        refused(() -> DownloadPolicy.https(null, "file:///tmp/fixture"));
        DownloadPolicy.checkChunk(100, 90, 10);
        refused(() -> DownloadPolicy.checkChunk(100, 90, 11));
        refused(() -> DownloadPolicy.checkChunk(Long.MAX_VALUE, Long.MAX_VALUE - 1, 2));
        refused(() -> DownloadPolicy.checkChunk(10, 11, 0));
        // Each try brings a tenth of the file and then the Wi-Fi drops: it goes on until the file is here.
        IOException lost = new IOException("Connection reset");
        DownloadPolicy.Retries r = new DownloadPolicy.Retries(0);
        for (int i = 1; i < 10; i++) wait(5, r.failed(i * 500_000_000L, true, lost));
        // Nothing new arrives (a file the server refuses): five waits, then the end.
        int[] waits = {10, 20, 40, 60, -1};
        for (int s : waits) wait(s, r.failed(4_500_000_000L, true, lost));
        r = new DownloadPolicy.Retries(700);
        wait(5, r.failed(700, true, lost));
        if (!r.count().equals(" (1 of 5)")) throw new AssertionError(r.count());
        // A server that starts the file over each time brings nothing new either.
        for (int s : waits) wait(s, r.failed(300, true, lost));
        // The router is on but the line is down for an hour: no try is the last one, and none counts afterwards.
        r = new DownloadPolicy.Retries(700);
        for (int i = 0; i < 60; i++) wait(i < 5 ? new int[]{5, 10, 20, 40, 60}[i] : 60, r.failed(700, false, lost));
        if (!r.count().isEmpty()) throw new AssertionError(r.count());
        wait(5, r.failed(700, true, lost));
        // A Wi-Fi where only Android's own check is blocked: a file the server refuses still ends.
        r = new DownloadPolicy.Retries(700);
        IOException gone = new DownloadPolicy.Refused("HTTP 404 for a file");
        wait(5, r.failed(700, false, gone));
        if (!r.count().equals(" (1 of 5)")) throw new AssertionError(r.count());
        for (int s : waits) wait(s, r.failed(700, false, gone));
        System.out.println("DownloadPolicyTest OK");
    }
}
