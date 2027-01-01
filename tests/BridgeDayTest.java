package com.thinkoff.tensorfold;

public class BridgeDayTest {
    static int n;
    static void check(boolean ok, String what) { n++; if (!ok) throw new AssertionError(what); }

    public static void main(String[] a) {
        final long h = 3600_000L, t = 1_800_000_000_000L;
        check(BridgeDay.state(0, 0, t) == BridgeDay.State.NOT_STARTED, "never connected");
        check(BridgeDay.state(t, t, t) == BridgeDay.State.RUNNING && BridgeDay.hoursLeft(t, t, t) == 24, "just connected");
        check(BridgeDay.hoursLeft(t, t, t + 1) == 24 && BridgeDay.hoursLeft(t, t, t + h) == 23, "rounded up");
        check(BridgeDay.state(t, t, t + 24 * h - 1) == BridgeDay.State.RUNNING
                && BridgeDay.hoursLeft(t, t, t + 24 * h - 1) == 1, "the last hour");
        check(BridgeDay.state(t, t, t + 24 * h) == BridgeDay.State.OVER && BridgeDay.hoursLeft(t, t, t + 24 * h) == 0, "over after 24 hours");
        check(BridgeDay.state(t, t + 25 * h, t + h) == BridgeDay.State.OVER, "the clock set back does not give it again");
        check(BridgeDay.state(t, t, t - 5 * h) == BridgeDay.State.RUNNING && BridgeDay.hoursLeft(t, t, t - 5 * h) == 24,
                "the clock set back at once: never more than 24 hours");
        check(BridgeDay.line(BridgeDay.State.RUNNING, 1).contains("1 hour left")
                && BridgeDay.line(BridgeDay.State.RUNNING, 5).contains("5 hours left"), "hour, hours");
        check(BridgeDay.line(BridgeDay.State.OVER, 0).contains("Subscribe"), "over: subscribe");
        check(BridgeDay.line(BridgeDay.State.NOT_STARTED, 0).contains("web search") && BridgeDay.line(BridgeDay.State.OVER, 0).contains("web search"),
                "the day is for the web search too");
        // The server said that the free day is over, the app's own day is not: no promise of a free web search.
        String fresh = BridgeDay.line(BridgeDay.State.NOT_STARTED, 0, true), running = BridgeDay.line(BridgeDay.State.RUNNING, 5, true);
        check(fresh.equals("The free day for web search is over. Your accounts are free for one day, from the first one you connect. After that they need Premium."), fresh);
        check(running.equals("The free day for web search is over. Your accounts are free for 5 more hours. After that they need Premium."), running);
        check(BridgeDay.line(BridgeDay.State.RUNNING, 1, true).contains("1 more hour."), "one hour");
        check(BridgeDay.line(BridgeDay.State.OVER, 0, true).equals(BridgeDay.line(BridgeDay.State.OVER, 0)), "both over: the line as before");
        for (BridgeDay.State s : BridgeDay.State.values())
            check(BridgeDay.line(s, 5, false).equals(BridgeDay.line(s, 5)), "the server said nothing: the line as before");
        check(BridgesCore.dayOverHint("Gmail").contains("Premium") && BridgesCore.dayOverHint("Gmail").contains("Gmail"), "the hint");
        for (BridgeDay.State s : BridgeDay.State.values()) for (boolean over : new boolean[] {true, false}) {
            check(BridgeDay.line(s, 5, over, true).equals(BridgeDay.line(s, 5, over)), "with accounts: the line as before");
            String alone = BridgeDay.line(s, 5, over, false);
            check(!alone.contains("account") && alone.contains("Premium"), "no accounts in this build: none in the line");
        }
        check(BridgeDay.line(BridgeDay.State.NOT_STARTED, 0, true, false).contains("is over"), "the server's word counts there too");
        System.out.println("BridgeDayTest: " + n + " checks passed");
    }
}
