package com.thinkoff.tensorfold;

/**
 * A sign-in waiting for its reply from the browser (Slack, Outlook), as one line to keep encrypted on the phone:
 * Android often closes the app behind the browser, and the reply then comes to a new process. No Android APIs;
 * tested in tests/SignInWaitTest.java.
 */
final class SignInWait {
    static final long KEPT_MS = 10 * 60_000L;
    static final String INTERRUPTED = "The sign-in was interrupted. Please connect again.";

    final String state, verifier, client;
    final long until;

    SignInWait(String state, String verifier, String client, long until) {
        this.state = state;
        this.verifier = verifier;
        this.client = client;
        this.until = until;
    }

    String line() { return until + " " + state + " " + verifier + " " + client; }

    /** The kept sign-in, or null when there is none, it is not readable or its ten minutes are over. */
    static SignInWait of(String line, long now) {
        String[] p = line == null ? new String[0] : line.split(" ");
        if (p.length != 4 || p[1].isEmpty() || p[2].isEmpty()) return null;
        try {
            long until = Long.parseLong(p[0]);
            return now >= until || until - now > KEPT_MS ? null : new SignInWait(p[1], p[2], p[3], until);
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
