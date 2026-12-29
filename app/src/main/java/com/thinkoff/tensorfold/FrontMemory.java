package com.thinkoff.tensorfold;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;

/**
 * nubia (RedMagic) and ZTE close every app over 3,500 MB as soon as it has left the screen, also when it is locked in
 * the recent apps and also with a foreground service (REDMAGIC 12 Pro, 26 Dec 2026: closed after 15 and 5 seconds).
 * There the model gets a large cache while one of our screens is visible, and gives most of it back when none is.
 * On other phones nothing changes.
 */
final class FrontMemory implements Application.ActivityLifecycleCallbacks {
    interface Engine { void background(boolean on); }

    /** Which of our screens are visible, without Android, so it can be tested. */
    static final class Screens {
        private final Engine engine;
        private int visible;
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

        /** turning: the screen only turns or folds, and the same one comes back at once. */
        synchronized void stopped(boolean turning) {
            if (visible > 0) visible--;   // a screen from before we counted
            if (visible == 0 && !turning && !behind) { behind = true; engine.background(true); }
        }
    }

    private static FrontMemory installed;
    private final Screens screens;

    private FrontMemory(Engine engine, boolean unseen) { screens = new Screens(engine, unseen); }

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
        java.util.concurrent.ExecutorService line = java.util.concurrent.Executors.newSingleThreadExecutor();
        installed = new FrontMemory(on -> line.execute(() -> EngineBridge.background(on)), unseen);
        app.registerActivityLifecycleCallbacks(installed);
    }

    @Override public void onActivityStarted(Activity a) { screens.started(); }
    @Override public void onActivityStopped(Activity a) { screens.stopped(a.isChangingConfigurations()); }
    @Override public void onActivityCreated(Activity a, Bundle b) { }
    @Override public void onActivityResumed(Activity a) { }
    @Override public void onActivityPaused(Activity a) { }
    @Override public void onActivitySaveInstanceState(Activity a, Bundle b) { }
    @Override public void onActivityDestroyed(Activity a) { }
}
