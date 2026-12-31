package com.thinkoff.tensorfold;

/**
 * The free day of the account bridges and the built-in web search (22 Dec 2026: "bridges is for one day free
 * first then asks to subscribe"): 24 hours from the first connected account or built-in search, then they are Premium. The same rules as the iPhone's
 * BridgeDay.swift. Pure, tested; BridgeAccess keeps the times.
 */
final class BridgeDay {
    private BridgeDay() {}

    static final long LENGTH_MS = 24L * 3600 * 1000;

    enum State { NOT_STARTED, RUNNING, OVER }

    /**
     * {@code start}: when the first account was connected or the first built-in search made, 0 if never. {@code latest}: the latest clock time seen
     * since, so setting the phone's clock back does not give the day again.
     */
    static State state(long start, long latest, long now) {
        if (start <= 0) return State.NOT_STARTED;
        return Math.max(now, latest) - start < LENGTH_MS ? State.RUNNING : State.OVER;
    }

    /** Whole hours left, rounded up: 24 at the start, 1 in the last hour, 0 when it is over or has not started. */
    static int hoursLeft(long start, long latest, long now) {
        if (state(start, latest, now) != State.RUNNING) return 0;
        long left = LENGTH_MS - (Math.max(now, latest) - start);
        return (int) Math.min(24, (left + 3600_000L - 1) / 3600_000L);
    }

    /** The line in Settings and in the connect sheets; empty when there is nothing to say. */
    static String line(State state, int hours) {
        switch (state) {
            case NOT_STARTED: return "Free for one day, from the first account you connect or your first built-in web search. After that it needs Premium.";
            case RUNNING: return "Free day: " + hours + (hours == 1 ? " hour" : " hours") + " left. After that it needs Premium.";
            default: return "Your free day is over. Subscribe to Premium to keep using your accounts and the built-in web search.";
        }
    }

    /** {@code accounts} false: this build offers no accounts (Accounts.ANY), so the free day and Premium are for web search alone. */
    static String line(State state, int hours, boolean searchOver, boolean accounts) {
        if (accounts) return line(state, hours, searchOver);
        if (state == State.OVER || searchOver) return "Your free day is over. Subscribe to Premium to keep using the built-in web search.";
        return state == State.NOT_STARTED ? "Free for one day, from your first built-in web search. After that it needs Premium." : line(state, hours);
    }

    /**
     * The same line when the search server said that this phone's free day is over ({@code searchOver}: it remembers one
     * from before the app was installed again) and the app's own day is not: the accounts still have theirs.
     */
    static String line(State state, int hours, boolean searchOver) {
        if (!searchOver || state == State.OVER) return line(state, hours);
        return "The free day for web search is over. " + (state == State.RUNNING
                ? "Your accounts are free for " + hours + (hours == 1 ? " more hour." : " more hours.")
                : "Your accounts are free for one day, from the first one you connect.") + " After that they need Premium.";
    }
}
