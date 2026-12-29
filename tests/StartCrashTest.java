package com.thinkoff.tensorfold;

/** Closing the app while the model loads is not a GPU crash. Reasons as in Android's ApplicationExitInfo. */
public final class StartCrashTest {
    private static void check(boolean ok, String what) { if (!ok) throw new AssertionError("FAIL: " + what); }

    public static void main(String[] args) {
        check(StartCrash.pid("Phone: x\nStage: GPU self-check\n" + StartCrash.line(4711)) == 4711, "the process is read back");
        check(StartCrash.pid("Phone: x\nStage: GPU self-check\n") == 0, "a marker from before has none");
        check(StartCrash.pid("Process: ?\n") == 0, "a broken line has none");

        check(StartCrash.gpu(5, 0, false), "native crash");
        check(StartCrash.gpu(2, 11, false), "ended by SIGSEGV");
        check(StartCrash.gpu(2, 6, false), "ended by SIGABRT");
        check(!StartCrash.gpu(2, 9, true), "ended by SIGKILL");
        check(!StartCrash.gpu(3, 9, true), "closed for memory");
        check(!StartCrash.gpu(10, 0, true), "swiped away or stopped by the person");
        check(!StartCrash.gpu(4, 0, true), "a Java error of the app");
        check(!StartCrash.gpu(16, 0, true), "the app was updated");

        check(StartCrash.unknown(0) && !StartCrash.unknown(3), "no word from Android");
        check(!StartCrash.gpu(0, 0, false), "unknown, once: the check runs again");
        check(StartCrash.gpu(0, 0, true), "unknown, twice in a row");
        System.out.println("StartCrashTest OK");
    }
}
