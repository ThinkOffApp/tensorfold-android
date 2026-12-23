package com.thinkoff.tensorfold;

import java.io.IOException;
import java.net.URL;

/** Rules shared by initial model requests and every redirect, including signed CDN URLs. */
final class DownloadPolicy {
    private DownloadPolicy() {}

    static URL https(URL base, String target) throws IOException {
        URL next = new URL(base, target);
        if (!"https".equalsIgnoreCase(next.getProtocol()) || next.getHost().isEmpty()) {
            throw new IOException("Model downloads require HTTPS");
        }
        return next;
    }

    static void checkChunk(long size, long written, int length) throws IOException {
        if (written < 0 || size < written || length < 0 || length > size - written) {
            throw new IOException("Model data exceeds the expected file size");
        }
    }
}
