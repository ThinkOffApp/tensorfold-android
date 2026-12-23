package com.thinkoff.tensorfold;

import android.content.Context;

/** This build reads no sensors and no location. */
final class EnvironmentReader {
    private EnvironmentReader() {}

    static boolean isQuestion(String text) { return false; }

    static String read(Context c, boolean online) { return "This app does not read the phone's place or sensors."; }
}
