package com.thinkoff.tensorfold;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import java.io.IOException;

/**
 * Makes one book, or records the voice of one, while the person does something else: a foreground service, so the app stays
 * alive behind others and with the screen off. The fields are for the screen, which comes and goes, and are used on the main thread only. When the whole
 * app is closed they are gone too; the draft on the disk then tells how far it was.
 */
public final class StoryService extends Service {
    private static final String CHANNEL = "story", STOP = "app.localfrontier.story.STOP";
    private static final int WORKING = 8767, READY = 8768;
    /** From the last progress on: the recorded voice may take longer than the pictures. A step that hangs lets the phone sleep. */
    private static final long AWAKE_MS = 60 * 60_000;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static StoryMaker maker;
    private static String wish, text;
    private static int done, total;
    private static boolean stopping;
    /** A book on the shelf that gets its voice, or null. */
    private static String book;
    private static StoryMaker.Result result;
    private static Runnable screen;
    private static StoryService service;

    private PowerManager.WakeLock awake;
    private boolean begun;
    private int lastStart;

    /** {@code newWish}: null to go on with the draft. From a visible screen, or Android does not let it start. */
    static void start(Context c, String newWish) {
        if (maker != null) return;
        Context app = c.getApplicationContext();
        begin(app, new StoryMaker(new StoryDraft(app.getFilesDir()), new StoryPhone(app), StoryService::tell), newWish, null);
    }

    /** Records the voice of a finished book. */
    static void record(Context c, StoryVoice.Reading reading) {
        if (maker != null) return;
        Context app = c.getApplicationContext();
        begin(app, new StoryMaker(reading, new StoryPhone(app), StoryService::tell), null, reading.book());
    }

    private static void tell(String line, int n, int of) { MAIN.post(() -> progress(line, n, of)); }

    private static void begin(Context app, StoryMaker work, String newWish, String finished) {
        maker = work;
        wish = newWish;
        book = finished;
        text = "Getting ready…";
        done = total = 0;
        stopping = false;
        result = null;
        app.getSystemService(NotificationManager.class).cancel(READY);
        try {
            app.startForegroundService(new Intent(app, StoryService.class));
        } catch (RuntimeException e) {
            maker = null;
            String error = "Android didn’t let the app start. Try again.";
            result = book == null ? new StoryMaker.Result(null, error, null) : new StoryMaker.Result(book, null, error);
        }
    }

    static void stop() {
        if (maker == null || stopping) return;
        stopping = true;
        maker.stop();
    }

    static boolean running() { return maker != null; }

    static boolean stopping() { return stopping; }

    /** What runs, or ran last, only records the voice of a finished book. */
    static boolean recording() { return book != null; }

    static String text() { return text; }

    /** The wish of a book that was just begun, or null: the draft has it. */
    static String wish() { return wish; }

    static int done() { return done; }

    static int total() { return total; }

    static boolean finished() { return result != null; }

    /** What became of the last run, once. */
    static StoryMaker.Result takeResult(Context c) {
        StoryMaker.Result last = result;
        result = null;
        if (last != null) c.getSystemService(NotificationManager.class).cancel(READY);
        return last;
    }

    /** That book was opened from the notification, so no screen needs to open it again. */
    static void seen(Context c, String book) {
        if (result != null && book.equals(result.book)) takeResult(c);
    }

    /** The visible screen, told on every change. Without one the notification tells the end. */
    static void show(Runnable changed) { screen = changed; }

    static void hide(Runnable changed) {
        if (screen == changed) screen = null;
    }

    private static void progress(String line, int n, int of) {
        if (maker == null) return;
        text = line;
        done = n;
        total = of;
        if (service != null && service.begun) {
            service.notify(WORKING, service.working());
            if (service.awake != null) service.awake.acquire(AWAKE_MS);   // counts from now again
        }
        if (screen != null) screen.run();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        lastStart = startId;
        if (intent != null && STOP.equals(intent.getAction())) {
            stop();
            if (maker == null) stopSelfResult(startId);
            return START_NOT_STICKY;
        }
        if (Build.VERSION.SDK_INT >= 34) startForeground(WORKING, working(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(WORKING, working());
        if (maker == null) {   // the app was closed between the tap and this start
            stopForeground(true);
            stopSelfResult(startId);
        } else if (!begun) {
            begun = true;
            service = this;
            awake = getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LocalFrontier:story");
            awake.setReferenceCounted(false);
            awake.acquire(AWAKE_MS);
            StoryMaker work = maker;
            String fresh = wish;
            new Thread(() -> work(work, fresh), "story").start();
        }
        return START_NOT_STICKY;
    }

    private void work(StoryMaker work, String fresh) {
        StoryMaker.Result end;
        try {
            if (fresh != null) new StoryDraft(getFilesDir()).begin(fresh);
            end = work.run();
        } catch (IOException e) {
            end = new StoryMaker.Result(null, e.getMessage(), null);
        }
        StoryMaker.Result last = end;
        MAIN.post(() -> finish(last));
    }

    private void finish(StoryMaker.Result last) {
        maker = null;
        result = last;
        begun = false;
        rest();
        stopForeground(true);
        if (screen != null) screen.run();
        else if (last.book != null || last.error != null) notify(READY, ready(last));
        stopSelfResult(lastStart);
    }

    private void rest() {
        if (awake != null && awake.isHeld()) awake.release();
        awake = null;
        if (service == this) service = null;
    }

    private void notify(int id, Notification n) { getSystemService(NotificationManager.class).notify(id, n); }

    /** Silent: a bedtime book must not ring when it is ready. */
    private Notification.Builder builder(Intent open, int request) {
        getSystemService(NotificationManager.class).createNotificationChannel(
                new NotificationChannel(CHANNEL, "Picture books", NotificationManager.IMPORTANCE_LOW));
        return new Notification.Builder(this, CHANNEL).setSmallIcon(android.R.drawable.ic_menu_edit)
                .setContentIntent(PendingIntent.getActivity(this, request, open,
                        PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT));
    }

    private Notification working() {
        Notification.Builder b = builder(StoryActivity.intent(this), WORKING)
                .setContentTitle(book == null ? "Making your picture book" : "Recording the voice of your book").setContentText(text)
                .setProgress(total, done, total == 0).setOngoing(true).setOnlyAlertOnce(true);
        if (Build.VERSION.SDK_INT >= 31) b.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_IMMEDIATE);
        if (!stopping) {
            PendingIntent stop = PendingIntent.getService(this, 0, new Intent(this, StoryService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder((Icon) null, "Stop", stop).build());
        }
        return b.build();
    }

    private Notification ready(StoryMaker.Result last) {
        String more = last.book == null ? last.error : last.note == null ? "Tap to open it." : last.note;
        return builder(last.book == null ? StoryActivity.intent(this) : BookActivity.intent(this, last.book), READY)
                .setContentTitle(last.book == null ? "Your picture book isn’t finished" : book == null ? "Your picture book is ready"
                        : last.note == null ? "Your book has its voice" : "The voice of your book")
                .setContentText(more).setStyle(new Notification.BigTextStyle().bigText(more)).setAutoCancel(true).build();
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public void onDestroy() {
        if (begun) stop();   // Android ended it. What is finished stays, and Continue goes on from there.
        rest();
        super.onDestroy();
    }
}
