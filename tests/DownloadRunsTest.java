package com.thinkoff.tensorfold;

/** Two models downloading at once: the first to finish must not end the service for the other. */
public final class DownloadRunsTest {
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError("FAIL: " + what); }
    private static void eq(Object want, Object got) { check(want.equals(got), "want " + want + ", got " + got); }

    public static void main(String[] args) {
        DownloadRuns r = new DownloadRuns();
        check(r.none() && !r.working(), "nothing runs at first");
        check(r.begin("qwen4", "Qwen4-35B-A3B"), "a first download");
        check(!r.begin("qwen4", "Qwen4-35B-A3B"), "the same model is one download");
        eq("Starting download…", r.text());
        eq(-1, r.pct());
        r.progress("qwen4", "Downloading · 12%", 12);
        eq("Qwen4-35B-A3B", r.title());
        eq("Downloading · 12%", r.text());

        r.begin("lfm3", "LFM3-1.7B");
        r.progress("lfm3", "Downloading · 40%", 40);
        eq("2 models", r.title());
        eq("Qwen4-35B-A3B 12% · LFM3-1.7B 40%", r.text());
        eq(26, r.pct());

        r.waiting("qwen4", true);
        check(r.working(), "the small one still needs the phone awake");
        check(r.end("lfm3"), "the small one is ready");
        check(!r.none(), "the large one goes on");
        check(!r.working(), "it only waits for the network");
        r.waiting("qwen4", false);
        check(r.working(), "the network is back");
        eq("Downloading · 12%", r.text());

        check(r.end("qwen4") && r.none(), "the last one ends the service");
        check(!r.end("qwen4"), "it ends once");
        check(!r.progress("qwen4", "Downloading · 13%", 13), "a late report shows nothing");
        r.waiting("qwen4", false);
        check(!r.working(), "a late report keeps nothing awake");
        System.out.println("DownloadRunsTest OK");
    }
}
