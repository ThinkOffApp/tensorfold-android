package com.thinkoff.tensorfold;

/** The download speed shown to the user: steady, over half a minute, without the pauses between files. */
public final class DownloadRateTest {
    static void check(boolean ok, String what) { if (!ok) throw new AssertionError(what); }
    static boolean near(double a, double b) { return Math.abs(a - b) < 0.05 * b; }

    public static void main(String[] args) {
        long mb = 1048576, t = 1000;
        DownloadRate r = new DownloadRate();
        check(r.mbps() == 0, "nothing yet");
        r.begin(t);
        r.add(5 * mb, t += 500);
        check(r.mbps() == 0, "half a second is too short to judge");
        double low = 1e9, high = 0;
        for (int i = 0; i < 200; i++) { // the connection jumps between 2 and 38 MB/s every half second
            r.add((i % 2 == 0 ? 1 : 19) * mb, t += 500);
            if (i > 40) { low = Math.min(low, r.mbps()); high = Math.max(high, r.mbps()); }
        }
        check(near((low + high) / 2, 20), "average of the jumps, got " + low + " to " + high);
        check(high - low < 1.5, "holds still, got " + low + " to " + high);
        double before = r.mbps();
        r.begin(t += 20_000); // 20 s of checking a hash
        r.add(10 * mb, t += 500);
        check(near(r.mbps(), before), "a pause between files does not count, got " + r.mbps());
        for (int i = 0; i < 70; i++) r.add(2 * mb, t += 500);
        check(near(r.mbps(), 4), "a real slowdown shows within half a minute, got " + r.mbps());
        for (int i = 0; i < 20; i++) r.add(0, t += 5000);
        check(r.mbps() < 0.01, "a stalled connection goes to zero");
        System.out.println("DownloadRateTest: all passed");
    }
}
