package com.thinkoff.tensorfold;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Whether the account bridges (Gmail, Google Calendar, Google Drive, Slack, Outlook) may be used.
 * In the Play builds: one free day from the first connected account or the first built-in web search, whichever comes
 * first, then with Premium (22 and 26 Dec 2026). The built-in search (BuiltInSearch) goes by the same day.
 * The other builds have no store to subscribe in, so what they have of the bridges (Outlook with the user's own
 * client ID) is not locked there.
 */
final class BridgeAccess {
    private BridgeAccess() {}

    /** Test builds may leave the bridges open without the free day: {@code -PTF_BRIDGES_FREE=1}. Never a public build. */
    static final boolean FREE = BuildConfig.BRIDGES_FREE;
    /** Whether this build locks at all; the lock also waits until Play really sells Premium here (Premium.sold). */
    private static final boolean LOCKS = BuildConfig.FLAVOR.equals("play") && !FREE;
    private static final String PREFS = "bridge_day", START = "start", LATEST = "latest", ASKED = "asked";

    static boolean open(Context c) {
        return !asks(c) || state(c) != BridgeDay.State.OVER;
    }

    /**
     * The free day counts and Premium can be bought. Never a lock without a way to open it: until Google Play has
     * offered the subscription on this phone once, the bridges stay open.
     */
    private static boolean asks(Context c) {
        return LOCKS && Premium.sold(c) && !Premium.active(c);
    }

    static BridgeDay.State state(Context c) {
        long now = System.currentTimeMillis();
        SharedPreferences p = prefs(c);
        long start = p.getLong(START, 0), latest = p.getLong(LATEST, 0);
        // Kept to the minute, so a look at the badge is not a write every time.
        if (start > 0 && now > latest + 60_000) p.edit().putLong(LATEST, now).apply();
        return BridgeDay.state(start, latest, now);
    }

    /**
     * The day starts with the first connected account or built-in web search; later ones, or connecting again, do not
     * restart it. It waits until Premium is sold here, so it never runs out before the app has said that there is one.
     */
    static void connected(Context c) {
        if (!asks(c)) return;
        SharedPreferences p = prefs(c);
        if (p.getLong(START, 0) > 0) return;
        long now = System.currentTimeMillis();
        p.edit().putLong(START, now).putLong(LATEST, now).apply();
        android.util.Log.i("TensorFold", "bridges: the free day has started");
    }

    /** "Free day: 5 hours left…", "Your free day is over…", or empty with Premium and in builds without it. */
    static String line(Context c) {
        if (!asks(c)) return "";
        SharedPreferences p = prefs(c);
        BridgeDay.State s = state(c);
        return BridgeDay.line(s, BridgeDay.hoursLeft(p.getLong(START, 0), p.getLong(LATEST, 0), System.currentTimeMillis()), BuiltInSearch.dayOver(c), Accounts.ANY);
    }

    /**
     * True once, the first time the app is in front after the free day ended and Play has given the price: the app asks
     * to subscribe then.
     */
    static boolean askNow(Context c) {
        if (open(c) || !Premium.canAsk(c) || prefs(c).getBoolean(ASKED, false)) return false;
        prefs(c).edit().putBoolean(ASKED, true).apply();
        return true;
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }
}
