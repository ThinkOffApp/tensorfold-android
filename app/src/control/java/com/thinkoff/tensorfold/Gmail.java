package com.thinkoff.tensorfold;

/**
 * Builds outside Google Play: no Gmail yet. The Play build signs in through Google Play services, which this build
 * does not carry (no Google libraries outside Play).
 */
final class Gmail {
    private Gmail() {}

    static final boolean OFFERED = false;

    static boolean connected(android.content.Context c) { return false; }

    static boolean kept(android.content.Context c) { return false; }

    static String email(android.content.Context c) { return ""; }

    static void connect(android.app.Activity a, java.util.function.Consumer<String> done) {
        done.accept("Gmail is in the Google Play version of LocalFrontier.");
    }

    static void connectAll(android.app.Activity a, java.util.function.Consumer<String> done) { connect(a, done); }

    static boolean onActivityResult(android.app.Activity a, int request, int result, android.content.Intent data) { return false; }

    static String token(android.content.Context c, boolean fresh) { return null; }

    static void disconnect(android.content.Context c, Runnable done) { done.run(); }
}
