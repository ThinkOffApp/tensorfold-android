package com.thinkoff.tensorfold;

/** Server mode's own GPU check: never in a room, never over an answer, never twice. */
public final class GpuCheckStartTest {
    private static int checks;
    private static void is(boolean want, boolean got, String what) {
        checks++;
        if (want != got) throw new AssertionError("FAIL: " + what);
    }

    public static void main(String[] args) {
        is(true, GpuCheckStart.now(true, false, false, false, () -> true), "Server mode on, nothing open: it starts");
        is(false, GpuCheckStart.now(true, false, true, false, () -> true), "a room is open: its messages could not be sent");
        is(false, GpuCheckStart.now(true, true, false, false, () -> true), "an answer is being written");
        is(false, GpuCheckStart.now(true, false, false, true, () -> true), "checked before");
        is(false, GpuCheckStart.now(true, false, false, false, () -> false), "the model is not on the phone");
        boolean[] looked = {false};
        is(false, GpuCheckStart.now(false, false, false, false, () -> looked[0] = true), "Server mode off");
        is(false, looked[0], "the files are not looked at for nothing");
        System.out.println("GpuCheckStartTest: " + checks + " checks passed");
    }
}
