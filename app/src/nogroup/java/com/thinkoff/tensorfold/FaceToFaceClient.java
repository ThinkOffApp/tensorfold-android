package com.thinkoff.tensorfold;

import android.app.Activity;

/** This build has no Group mode: never on, never listens, never sends. */
final class FaceToFaceClient {
    interface StatusSink {
        void onFaceToFaceStatus(String status);

        void onFaceToFaceLine(String who, String text);

        default void onFaceToFacePage(String html) {}

        default void onFaceToFaceNote(String text) {}
    }

    static final long FLOOR_MS = 15_000L;

    FaceToFaceClient(Activity activity, StatusSink sink) {}

    void refresh() {}

    void restart() {}

    void destroy() {}

    void leaveGroup() {}

    boolean isOn() { return false; }

    boolean isTextOnly() { return false; }

    void setTextOnly(boolean on, boolean tell) {}

    void typed(String text) {}

    boolean personHasFloor() { return false; }

    void letPersonSpeak(boolean tell) {}

    boolean someoneIsBusy() { return false; }

    void newTalk() {}

    void setCoWorkOverlay(CoWorkOverlay overlay) {}
}
