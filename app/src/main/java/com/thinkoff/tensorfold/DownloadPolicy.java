package com.thinkoff.tensorfold;

import java.io.IOException;
import java.net.URL;

/** Rules shared by initial model requests and every redirect, including signed CDN URLs. */
final class DownloadPolicy {
    private DownloadPolicy() {}

    /** The server answered, but not with the file: the line works, whatever Android says about the network. */
    static final class Refused extends IOException {
        Refused(String message) { super(message); }
    }

    static URL https(URL base, String target) throws IOException {
        URL next = new URL(base, target);
        if (!"https".equalsIgnoreCase(next.getProtocol()) || next.getHost().isEmpty()) {
            throw new Refused("Model downloads require HTTPS");
        }
        return next;
    }

    static void checkChunk(long size, long written, int length) throws IOException {
        if (written < 0 || size < written || length < 0 || length > size - written) {
            throw new Refused("Model data exceeds the expected file size");
        }
    }

    /**
     * How long one file is tried. Only failures in a row without a new byte count: a 5 GB file over a Wi-Fi that drops
     * every few minutes still arrives, a file the server refuses still ends.
     */
    static final class Retries {
        private static final int[] WAIT_S = {5, 10, 20, 40, 60};
        private long most;
        private int failures;
        private boolean counted = true;

        /** {@code size}: what is on the phone before the first try. */
        Retries(long size) { most = size; }

        /**
         * A try failed with {@code size} bytes on the phone: seconds until the next one, or -1 to give up. While the
         * phone is not {@code online} no failure is the last one, except when the server itself refused.
         */
        int failed(long size, boolean online, IOException why) {
            online |= why instanceof Refused;
            if (size > most || online != counted) failures = 0;
            most = Math.max(most, size);
            if (online && failures >= WAIT_S.length) return -1;
            counted = online;
            failures = Math.min(failures + 1, WAIT_S.length);
            return WAIT_S[failures - 1];
        }

        /** " (2 of 5)", or nothing when it goes on until the internet is back. */
        String count() { return counted ? " (" + failures + " of " + WAIT_S.length + ")" : ""; }
    }
}
