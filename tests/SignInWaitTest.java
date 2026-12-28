package com.thinkoff.tensorfold;

/** A sign-in finished in a new process: what was kept is what comes back, for ten minutes. */
public final class SignInWaitTest {
    private static void check(boolean value, String what) {
        if (!value) throw new AssertionError(what);
    }

    public static void main(String[] args) {
        long now = 1_800_000_000_000L;
        String line = new SignInWait("st-1_a", "ver-2_b", "123.456", now + SignInWait.KEPT_MS).line();
        SignInWait back = SignInWait.of(line, now + 60_000);
        check(back != null && back.state.equals("st-1_a") && back.verifier.equals("ver-2_b") && back.client.equals("123.456"), "kept sign-in " + line);
        check(SignInWait.of(line, now + SignInWait.KEPT_MS) == null, "too late");
        check(SignInWait.of(line, now - 60_000) == null, "clock set back");
        for (String bad : new String[] {null, "", "x a b c", "1 2", line + " more"}) check(SignInWait.of(bad, now) == null, "unreadable: " + bad);
        System.out.println("SignInWaitTest: all passed");
    }
}
