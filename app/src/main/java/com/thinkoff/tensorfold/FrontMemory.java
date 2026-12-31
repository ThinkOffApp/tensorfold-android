package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

/**
 * nubia (RedMagic) and ZTE close every app over 3,500 MB as soon as it has left the screen, also when it is locked in
 * the recent apps and also with a foreground service (REDMAGIC 12 Pro, 26 Dec 2026: closed after 15 and 5 seconds).
 * There the model gets a large cache while one of our screens is in front, and gives most of it back when none is. A
 * question of Android's or another app's sheet on top of ours counts as "left" too: our screen is still visible then
 * and is never stopped, and the app was closed 14 seconds after "Complete action using" came up (29 Dec 2026).
 * On other phones nothing changes.
 */
final class FrontMemory implements Application.ActivityLifecycleCallbacks {
    interface Engine { void background(boolean on); }

    /** From one of our screens to the next takes less than this; a question that stays longer counts as on top. */
    private static final long COVERED_MS = 700;

    /** Which of our screens are visible and in front, without Android, so it can be tested. */
    static final class Screens {
        private final Engine engine;
        private int visible;
        private int front;
        private boolean behind;

        /** unseen: the process was started without a screen, by Server mode or a connected app. */
        Screens(Engine engine, boolean unseen) {
            this.engine = engine;
            behind = unseen;
            if (unseen) engine.background(true);
        }

        synchronized void started() {
            visible++;
            if (behind) { behind = false; engine.background(false); }
        }

        synchronized void resumed() {
            front++;
            if (behind) { behind = false; engine.background(false); }
        }

        synchronized void paused() { if (front > 0) front--; }

        /** A moment after a screen started or paused: visible, but something else is still on top. */
        synchronized void settled() {
            if (visible > 0 && front == 0 && !behind) { behind = true; engine.background(true); }
        }

        /** turning: the screen only turns or folds, and the same one comes back at once. */
        synchronized void stopped(boolean turning) {
            if (visible > 0) visible--;   // a screen from before we counted
            if (visible == 0 && !turning && !behind) { behind = true; engine.background(true); }
        }
    }

    private static FrontMemory installed;
    private final Screens screens;
    private final java.util.concurrent.ScheduledExecutorService line;

    private FrontMemory(java.util.concurrent.ScheduledExecutorService line, boolean unseen) {
        this.line = line;
        screens = new Screens(on -> line.execute(() -> EngineBridge.background(on)), unseen);
    }

    private void settle() { line.schedule(screens::settled, COVERED_MS, java.util.concurrent.TimeUnit.MILLISECONDS); }

    static boolean needed(String maker) {
        return "nubia".equalsIgnoreCase(maker) || "ZTE".equalsIgnoreCase(maker) || "REDMAGIC".equalsIgnoreCase(maker);
    }

    /** This phone and this engine: large in front, small behind. */
    static boolean works() { return needed(android.os.Build.MANUFACTURER) && EngineBridge.canGiveMemoryBack(); }

    /**
     * From a screen's onCreate, before it becomes visible (unseen = false), and before each run of the engine
     * (unseen = true), which is the first call when no screen of ours was opened. Only the first call counts.
     */
    static synchronized void install(Application app, boolean unseen) {
        if (installed != null || !works()) return;
        // In order and off the screen's thread: giving 3 GB back can take a moment.
        installed = new FrontMemory(java.util.concurrent.Executors.newSingleThreadScheduledExecutor(), unseen);
        app.registerActivityLifecycleCallbacks(installed);
    }

    @Override public void onActivityStarted(Activity a) { screens.started(); settle(); }
    @Override public void onActivityStopped(Activity a) { screens.stopped(a.isChangingConfigurations()); }
    @Override public void onActivityCreated(Activity a, Bundle b) { }
    @Override public void onActivityResumed(Activity a) { screens.resumed(); }
    @Override public void onActivityPaused(Activity a) { screens.paused(); settle(); }
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
    @Override public void onActivityDestroyed(Activity a) { }
}
