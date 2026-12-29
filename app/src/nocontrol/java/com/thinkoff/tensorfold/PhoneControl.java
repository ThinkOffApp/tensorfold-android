package com.thinkoff.tensorfold;

import android.app.Activity;
import android.content.Context;

import java.util.function.Consumer;

/**
 * Play builds: no phone control. This stub keeps ChatActivity the same; the real implementation, with its
 * accessibility service, is in src/phonecontrol for the lab GitHub build and the control build. Google Play may
 * refuse an app that declares an accessibility service, so the Play build must never carry it.
 */
final class PhoneControl {
    private PhoneControl() {}

    static final boolean EDITION = false;

    static boolean enabled(Context c) {
        return false;
    }

    static void setEnabled(Context c, boolean on) {}

    static boolean serviceOn() {
        return false;
    }

    static boolean ready(Context c) {
        return false;
    }

    static String toolLines() {
        return "";
    }

    static boolean handles(String tool) {
        return false;
    }

    static void beginTurn() {}

    static boolean stopped() {
        return false;
    }

    static boolean over() {
        return true;
    }

    static String why() {
        return "phone control is not in this build";
    }

    static void stop() {}

    static String older(String toolContent) {
        return toolContent;
    }

    static AgentTools.Result run(Context c, AgentTools.Call call, Consumer<String> onLine) {
        return AgentTools.Result.refused("phone control is not in this build");
    }

    static void finishTurn(String answer) {}

    static void chatShown() {}

    static void attach(java.util.function.Function<String, Boolean> takesLine) {}

    static boolean copyToStory(Context c, String strokes, boolean modelLoaded) { return false; }

    static long settleMs(Context c, String partial) { return 0; }

    static void expect(Context c, android.content.Intent i) {}

    static String pick(Context c, java.util.List<String> guesses) { return guesses.get(0).trim(); }

    static boolean needsSetup(Context c, String line, java.util.function.Predicate<String> installed) { return false; }

    static boolean direct(Context c, String line, boolean chatInFront, Consumer<String> done) {
        return false;
    }

    static void showSetup(Activity a) {}

    static String setupStatusSubtitle(Context c) { return ""; }

    static String setupStatusBadge(Context c) { return ""; }

    static void askSwitch(Activity a) {}
}
