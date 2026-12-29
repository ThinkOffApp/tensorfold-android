package com.thinkoff.tensorfold;

/** The automatic expert cache and the saved prompt starts by maker and memory. Run on the phone's runtime: EngineSetup needs android.jar. */
public final class AutomaticCacheTest {
    private static void is(int want, String maker, long total, long avail) { is(want, maker, total, avail, false); }

    private static void is(int want, String maker, long total, long avail, boolean givesBack) {
        int got = EngineSetup.automaticCacheMb(maker, total, avail, givesBack);
        if (got != want) throw new AssertionError(maker + " " + total + "/" + avail + ": " + got + ", expected " + want);
    }

    private static void typed(int want, String maker, int typedMb, boolean givesBack) {
        int got = EngineSetup.typedCacheMb(maker, typedMb, givesBack);
        if (got != want) throw new AssertionError(maker + " typed " + typedMb + ": " + got + ", expected " + want);
    }

    private static void start(boolean want, String maker, long avail, boolean low, boolean before) {
        if (EngineSetup.savedStarts(maker, avail, low, before) != want)
            throw new AssertionError("start " + maker + " " + avail + " " + low + " " + before + ", expected " + want);
    }

    public static void main(String[] args) {
        is(1280, "nubia", 15213, 9000);   // 1536 was closed in the background (REDMAGIC 12 Pro, 25 Dec 2026)
        is(1280, "ZTE", 15213, 9000);
        is(1280, "REDMAGIC", 15213, 9000);
        is(800, "nubia", 15213, 3000);
        is(4608, "nubia", 15213, 9000, true);    // an engine that gives memory back when the app leaves the screen
        is(3800, "nubia", 15213, 6000, true);
        is(3072, "ZTE", 11300, 7000, true);
        is(4608, "samsung", 15213, 9000, true);
        is(4608, "samsung", 15213, 9000);
        is(2800, "samsung", 15213, 5000);
        is(3072, "samsung", 11300, 7000);   // Fold8, as before
        is(1800, "samsung", 11300, 4000);
        is(512, "samsung", 11300, 1000);
        if (!EngineSetup.givesBack(true, true, true)) throw new AssertionError("Qwen4 in Fast Mode gives back");
        if (EngineSetup.givesBack(true, true, false)) throw new AssertionError("Exact Mode cannot give back");
        if (EngineSetup.givesBack(true, false, true)) throw new AssertionError("other models cannot give back");
        if (EngineSetup.givesBack(false, true, true)) throw new AssertionError("other phones or an older engine");
        typed(1280, "nubia", 4608, false);   // Exact Mode: it stays in memory when the app leaves the screen
        typed(1000, "nubia", 1000, false);
        typed(4608, "nubia", 4608, true);
        typed(4608, "samsung", 4608, false);
        start(true, "samsung", 5000, false, false);
        start(true, "samsung", 1133, false, false);
        start(false, "samsung", 1132, false, false);
        start(false, "samsung", 5000, true, false);
        start(false, "nubia", 5000, false, false);
        start(false, "ZTE", 5000, false, true);
        start(false, "REDMAGIC", 5000, false, false);
        // The saved starts take free memory themselves. That alone does not free them again.
        start(true, "samsung", 1133 - EngineSetup.SAVED_STARTS_MB, false, true);
        start(false, "samsung", 927, false, true);
        start(false, "samsung", 5000, true, true);
        // RAM-tiered Connect context window options.
        if (!java.util.Arrays.equals(EngineSetup.allowedConnectContexts(8000, true), new int[]{4096}))
            throw new AssertionError("8 GB Qwen4 allowed contexts");
        if (!java.util.Arrays.equals(EngineSetup.allowedConnectContexts(12000, true), new int[]{4096, 8192}))
            throw new AssertionError("12 GB Qwen4 allowed contexts");
        if (!java.util.Arrays.equals(EngineSetup.allowedConnectContexts(16000, true), new int[]{4096, 8192, 12288, 16384}))
            throw new AssertionError("16 GB Qwen4 allowed contexts");
        if (!java.util.Arrays.equals(EngineSetup.allowedConnectContexts(16000, false), new int[]{4096}))
            throw new AssertionError("non-Qwen4 allowed contexts");
        if (EngineSetup.defaultConnectMaxCtx(8000, true) != 4096) throw new AssertionError("8 GB default");
        if (EngineSetup.defaultConnectMaxCtx(12000, true) != 4096) throw new AssertionError("12 GB default");
        if (EngineSetup.defaultConnectMaxCtx(16000, true) != 4096) throw new AssertionError("16 GB default");
        if (EngineSetup.defaultConnectMaxCtx(16000, false) != 4096) throw new AssertionError("non-Qwen4 default");
        System.out.println("AutomaticCacheTest: 39 checks passed");
    }
}
