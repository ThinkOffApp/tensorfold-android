package com.thinkoff.tensorfold;

import java.io.IOException;
import java.net.URL;

public final class DownloadPolicyTest {
    interface Action { void run() throws IOException; }
    private static void refused(Action action) throws IOException {
        try { action.run(); } catch (IOException expected) { return; }
        throw new AssertionError("Expected refusal");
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
        System.out.println("DownloadPolicyTest OK");
    }
}
