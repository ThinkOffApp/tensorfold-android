package com.thinkoff.tensorfold;

import java.util.ArrayDeque;

/**
 * Download speed over the last half minute, so the number on screen holds still (22 Dec 2026). The same window
 * as RateEstimator on the iPhone. Only the time spent receiving counts: between files the app checks hashes, and that
 * pause must not pull the speed down.
 */
final class DownloadRate {
    static final long WINDOW_MS = 30_000, MIN_SPAN_MS = 3_000;

    private final ArrayDeque<long[]> samples = new ArrayDeque<>(); // {receiving time in ms, bytes received}
    private long active, bytes, last = -1;

    /** A file starts or resumes at this moment; the time since the last bytes does not count. */
    void begin(long nowMs) {
        last = nowMs;
        if (samples.isEmpty()) samples.add(new long[]{active, bytes});
    }

    void add(long received, long nowMs) {
        if (last < 0) begin(nowMs);
        active += Math.max(0, nowMs - last);
        last = nowMs;
        bytes += received;
        samples.add(new long[]{active, bytes});
        while (samples.size() > 2 && active - samples.peekFirst()[0] > WINDOW_MS) samples.removeFirst();
    }

    /** Megabytes (1024 * 1024) a second; 0 until there are three seconds to judge by. */
    double mbps() {
        if (samples.isEmpty()) return 0;
        long[] first = samples.peekFirst(), end = samples.peekLast();
        long span = end[0] - first[0];
        return span < MIN_SPAN_MS ? 0 : (end[1] - first[1]) / 1048576.0 / (span / 1000.0);
    }
}
