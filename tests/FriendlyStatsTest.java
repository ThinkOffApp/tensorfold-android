package com.thinkoff.tensorfold;

/** The stats line's plain words: from the measured speed only, nothing without a measurement; the heat steps. */
public final class FriendlyStatsTest {
    private static void check(boolean value, String what) {
        if (!value) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        check("about 8 words a second".equals(FriendlyStats.wordsLine(11.1)), "11.1 -> 8.325");
        check("about 7 words a second".equals(FriendlyStats.wordsLine(9.0)), "9.0 -> 6.75");
        check("about 1 word a second".equals(FriendlyStats.wordsLine(1.4)), "1.4 -> 1.05");
        check("less than 1 word a second".equals(FriendlyStats.wordsLine(0.5)), "0.5 -> 0.375");
        check(FriendlyStats.wordsLine(0) == null, "0");
        check(FriendlyStats.wordsLine(-1) == null, "negative");
        check(FriendlyStats.wordsLine(Double.NaN) == null, "NaN");
        check(FriendlyStats.wordsLine(Double.POSITIVE_INFINITY) == null, "infinity");

        // PowerManager.THERMAL_STATUS_NONE .. THERMAL_STATUS_SHUTDOWN are 0 .. 6.
        check(FriendlyStats.heat(0) == FriendlyStats.Heat.COOL, "none");
        check(FriendlyStats.heat(1) == FriendlyStats.Heat.WARM, "light");
        check(FriendlyStats.heat(2) == FriendlyStats.Heat.WARM, "moderate");
        check(FriendlyStats.heat(3) == FriendlyStats.Heat.WARM, "severe");
        check(FriendlyStats.heat(4) == FriendlyStats.Heat.HOT, "critical");
        check(FriendlyStats.heat(6) == FriendlyStats.Heat.HOT, "shutdown");
        System.out.println("FriendlyStatsTest ok");
    }
}
