package com.thinkoff.tensorfold;

/**
 * Builds outside Google Play: no Google Calendar yet, like Gmail. The Play build signs in through Google Play services,
 * which this build does not carry (no Google libraries outside Play).
 */
final class GoogleCalendar {
    private GoogleCalendar() {}

    static final boolean OFFERED = false;

    static boolean connected(android.content.Context c) { return false; }

    static String email(android.content.Context c) { return ""; }

    static void connect(android.app.Activity a, java.util.function.Consumer<String> done) {
        done.accept("Google Calendar is in the Google Play version of LocalFrontier.");
    }

    static String token(android.content.Context c, boolean fresh) { return null; }

    static void disconnect(android.content.Context c, Runnable done) { done.run(); }
}
