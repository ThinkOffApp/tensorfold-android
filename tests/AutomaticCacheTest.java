package com.thinkoff.tensorfold;

/** The automatic expert cache and the saved prompt start by maker and memory. Run on the phone's runtime: EngineSetup needs android.jar. */
public final class AutomaticCacheTest {
    private static void is(int want, String maker, long total, long avail) {
        int got = EngineSetup.automaticCacheMb(maker, total, avail);
        if (got != want) throw new AssertionError(maker + " " + total + "/" + avail + ": " + got + ", expected " + want);
    }

    private static void start(int want, String maker, long avail, boolean low, int before) {
        int got = EngineSetup.savedStartMb(maker, avail, low, before);
        if (got != want) throw new AssertionError("start " + maker + " " + avail + " " + low + " " + before + ": " + got + ", expected " + want);
    }

    public static void main(String[] args) {
        is(1536, "nubia", 15213, 9000);
        is(1536, "ZTE", 15213, 9000);
        is(800, "nubia", 15213, 3000);
        is(4608, "samsung", 15213, 9000);
        is(2800, "samsung", 15213, 5000);
        is(3072, "samsung", 11300, 7000);   // Fold8, as before
        is(1800, "samsung", 11300, 4000);
        is(512, "samsung", 11300, 1000);
        start(160, "samsung", 5000, false, 0);
        start(160, "samsung", 1088, false, 0);
        start(0, "samsung", 1087, false, 0);
        start(0, "samsung", 5000, true, 0);
        start(0, "nubia", 5000, false, 0);
        start(0, "ZTE", 5000, false, 0);
        // The saved start takes 123 MB and more of the free memory itself. That alone does not free it again.
        start(160, "samsung", 1200, false, 0);
        start(160, "samsung", 1200 - 132, false, 160);
        start(160, "samsung", 1088 - 160, false, 160);
        start(0, "samsung", 927, false, 160);
        start(0, "samsung", 1000, false, 0);
        start(0, "samsung", 5000, true, 160);
        start(0, "nubia", 5000, false, 160);
        // Qwen4 with its draft head, as the engine counts it: two banks of recurrent state in 30 layers and the tails
        // of the convolutions, then keys and values of 10 layers and the draft head for each token.
        long fixed = 30L * 2 * (32 * 128 * 128 * 4 + 3 * 8192 * 2) + 2 * 3 * 3 * 8192 * 2 + 8192 * 2, token = 11 * 2 * 2 * 256 * 2 + 4;
        if ((fixed + 1680 * token) >> 20 != 159 || (fixed + 2188 * token) >> 20 != 170) throw new AssertionError("not the engine's size");
        long tokens = (((long) EngineSetup.SAVED_START_MB << 20) - fixed) / token;
        if (tokens < 1700) throw new AssertionError("the saved start holds " + tokens + " tokens");
        System.out.println("AutomaticCacheTest: 23 checks passed");
    }
}
