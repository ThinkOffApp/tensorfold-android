package com.thinkoff.tensorfold;

/** The automatic expert cache by maker and memory. Run on the phone's runtime: EngineSetup needs android.jar. */
public final class AutomaticCacheTest {
    private static void is(int want, String maker, long total, long avail) {
        int got = EngineSetup.automaticCacheMb(maker, total, avail);
        if (got != want) throw new AssertionError(maker + " " + total + "/" + avail + ": " + got + ", expected " + want);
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
        System.out.println("AutomaticCacheTest: 8 checks passed");
    }
}
