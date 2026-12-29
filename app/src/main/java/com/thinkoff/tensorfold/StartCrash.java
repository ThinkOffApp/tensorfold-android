package com.thinkoff.tensorfold;

import android.app.ApplicationExitInfo;

/**
 * Whether a start marker that was left behind (see ChatActivity.markEngineStart) means that the GPU took the app down.
 * The same marker stays when the app is swiped away, closed for memory or updated while the model loads, and that says
 * nothing about the GPU.
 */
final class StartCrash {
    private static final String PROCESS = "Process: ";

    private StartCrash() {}

    static String line(int pid) { return PROCESS + pid + "\n"; }

    /** The process that wrote the marker, or 0. */
    static int pid(String marker) {
        for (String line : marker.split("\n")) {
            if (!line.startsWith(PROCESS)) continue;
            try { return Integer.parseInt(line.substring(PROCESS.length()).trim()); } catch (NumberFormatException e) { return 0; }
        }
        return 0;
    }

    /** Android has no word on why the process ended: Android 9 and 10 never do. */
    static boolean unknown(int reason) { return reason == ApplicationExitInfo.REASON_UNKNOWN; }

    /**
     * {@code reason} and {@code status} as in ApplicationExitInfo. {@code again}: the marker before this one was left
     * behind too, which decides where the reason is not known.
     */
    static boolean gpu(int reason, int status, boolean again) {
        if (unknown(reason)) return again;
        if (reason == ApplicationExitInfo.REASON_CRASH_NATIVE) return true;
        if (reason != ApplicationExitInfo.REASON_SIGNALED) return false;
        switch (status) {
            case 4: case 5: case 6: case 7: case 8: case 11: case 31:   // SIGILL, TRAP, ABRT, BUS, FPE, SEGV, SYS
                return true;
            default:   // SIGKILL and the like come from outside
                return false;
        }
    }
}
