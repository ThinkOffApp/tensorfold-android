package com.thinkoff.tensorfold;

/** Builds outside Google Play: no Play Billing, no Premium (everything free stays free). */
final class Premium {
    private Premium() {}

    static void start(android.content.Context c) {}

    static boolean sold(android.content.Context c) { return false; }

    static boolean active(android.content.Context c) { return false; }

    static String token(android.content.Context c) { return null; }

    static boolean canAsk(android.content.Context c) { return false; }

    static void onChange(Runnable r) {}

    static void drop(Runnable r) {}

    static void show(android.app.Activity a) {}
}
