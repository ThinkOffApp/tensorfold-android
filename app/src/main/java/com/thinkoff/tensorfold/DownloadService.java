package com.thinkoff.tensorfold;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;

import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Runs the model download as a foreground service (type dataSync) so it keeps going with the
 * screen off or the app in the background. Holds a Wi-Fi lock and a partial wake lock while it runs. Two models can
 * download at once: the service, its locks and its notification are for all of them and stay until the last has ended.
 * The activity shows progress through {@link #ui}; the service owns the notification.
 */
public class DownloadService extends Service {

    static final String ACTION_START = "com.thinkoff.tensorfold.download.START";
    static final String ACTION_PAUSE = "com.thinkoff.tensorfold.download.PAUSE";
    private static final String CHANNEL = "model_download";
    private static final int NOTIFICATION_ID = 41;
    private static final String TIME_LIMIT = "Android pauses a download after 6 hours. Open LocalFrontier and resume it.";

    /** Progress listener of the visible activity, or null. */
    private static volatile ModelDownloader.Listener ui;
    /** The model that listener shows: another model's download, still running from before, must not speak for it. */
    private static volatile String uiModel;

    /** Multi-model observer for screens that show more than one download row (e.g. Dreamworld New story). */
    interface Observer {
        void onProgress(String modelId, long done, long total, String phase);
        void onWaiting(String modelId, boolean waiting, String phase);
        void onComplete(String modelId);
        void onPaused(String modelId, long done, long total);
        void onError(String modelId, String message);
    }

    private static final CopyOnWriteArrayList<Observer> observers = new CopyOnWriteArrayList<>();

    static void observe(Observer o) {
        if (o != null && !observers.contains(o)) observers.add(o);
    }

    static void unobserve(Observer o) {
        if (o != null) observers.remove(o);
    }

    static void show(ModelSpec model, ModelDownloader.Listener listener) {
        ui = null;
        uiModel = model == null ? null : model.id;
        ui = listener;
    }

    private static ModelDownloader.Listener listener(ModelSpec model) {
        ModelDownloader.Listener l = ui;
        return model.id.equals(uiModel) ? l : null;
    }

    private WifiManager.WifiLock wifiLock;
    private PowerManager.WakeLock wakeLock;
    private NotificationManager nm;
    /** Changed with this service locked: a download may end on its thread just as another one starts. */
    private final DownloadRuns runs = new DownloadRuns();
    private int lastStartId;
    /** Android's time limit ended the downloads, not the person. */
    private volatile boolean timedOut;

    static void start(Context ctx) {
        start(ctx, ModelSpec.current(ctx));
    }

    private static final String EXTRA_MODEL = "model";

    /** A model that need not be the one chats run on: one that draws pictures (ImageModels). */
    static void start(Context ctx, ModelSpec model) {
        Intent i = new Intent(ctx, DownloadService.class).setAction(ACTION_START).putExtra(EXTRA_MODEL, model.id);
        if (Build.VERSION.SDK_INT >= 26) ctx.startForegroundService(i); else ctx.startService(i);
    }

    /** The Pause button in the app: the model it shows. The notification's pauses every download. */
    static void pause(Context ctx) {
        pause(ctx, ModelSpec.current(ctx));
    }

    static void pause(Context ctx, ModelSpec model) {
        try {
            ModelDownloader.get(ctx, model).pause();
        } catch (Exception ignored) {
        }
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "Model download",
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription("Progress of the one-time model download");
            nm.createNotificationChannel(ch);
        }
    }

    @Override
    public synchronized int onStartCommand(Intent intent, int flags, int startId) {
        lastStartId = startId;
        String action = intent == null ? null : intent.getAction();
        if (ACTION_PAUSE.equals(action)) {
            ModelDownloader.pauseAll();
            if (runs.none()) stopSelf(startId);
            return START_NOT_STICKY;
        }
        ModelSpec asked = intent == null ? null : ModelSpec.byId(intent.getStringExtra(EXTRA_MODEL));
        final ModelSpec model = asked != null ? asked : ModelSpec.current(this);
        boolean begun = runs.begin(model.id, model.label);
        Notification n = progress();
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
        } else {
            startForeground(NOTIFICATION_ID, n);
        }
        ModelDownloader dl;
        try {
            dl = ModelDownloader.get(this, model);
        } catch (Exception e) {
            String msg = "Download could not start: " + e.getMessage();
            for (Observer o : observers) o.onError(model.id, msg);
            finish(model, msg);
            return START_NOT_STICKY;
        }
        if (dl.isRunning()) {
            if (begun) finish(model, null);   // cut off a moment ago and still ending: nothing new has started
            return START_NOT_STICKY;
        }
        timedOut = false;
        nm.cancel(model.id, NOTIFICATION_ID + 1);
        awake(model, false);
        dl.start(new ModelDownloader.Listener() {
            private long lastNotifyMs;
            private volatile String lastPhase = "";

            @Override
            public void onProgress(long d, long tot, int idx, int cnt, String file, double mbps, String phase) {
                lastPhase = phase == null ? "" : phase;
                long now = System.currentTimeMillis();
                if (now - lastNotifyMs >= 1000) {
                    lastNotifyMs = now;
                    int pct = tot > 0 ? (int) ((d * 100L) / tot) : 0;
                    String spd = mbps > 0.05 ? String.format(Locale.US, " · %.1f MB/s", mbps) : "";
                    synchronized (DownloadService.this) {
                        if (runs.progress(model.id, phase + " · " + pct + "%" + spd, pct)) nm.notify(NOTIFICATION_ID, progress());
                    }
                }
                ModelDownloader.Listener l = listener(model);
                if (l != null) l.onProgress(d, tot, idx, cnt, file, mbps, phase);
                for (Observer o : observers) o.onProgress(model.id, d, tot, lastPhase);
            }

            @Override
            public void onWaiting(boolean waiting) {
                lastNotifyMs = 0;   // what it waits for shows at once
                awake(model, waiting);
                for (Observer o : observers) o.onWaiting(model.id, waiting, lastPhase);
            }

            @Override
            public void onComplete() {
                ModelDownloader.Listener l = listener(model);
                if (l != null) l.onComplete();
                for (Observer o : observers) o.onComplete(model.id);
                finish(model, "Model ready. Runs fully offline from now on.");
            }

            @Override
            public void onPaused(long d, long tot) {
                ModelDownloader.Listener l = listener(model);
                if (l != null) {
                    if (timedOut) l.onError(TIME_LIMIT); else l.onPaused(d, tot);
                }
                for (Observer o : observers) {
                    if (timedOut) o.onError(model.id, TIME_LIMIT);
                    else o.onPaused(model.id, d, tot);
                }
                finish(model, null);
            }

            @Override
            public void onError(String message) {
                ModelDownloader.Listener l = listener(model);
                if (l != null) l.onError(message);
                for (Observer o : observers) o.onError(model.id, message);
                finish(model, "Download stopped: " + message);
            }
        });
        return START_NOT_STICKY;
    }

    /**
     * Android 15+ limits dataSync services to 6 hours a day, until the app is opened again, and closes the app when the
     * service does not end within seconds. So it ends here, and the downloads after it, as soon as they notice.
     */
    @Override
    public synchronized void onTimeout(int startId, int fgsType) {
        timedOut = true;
        ModelDownloader.pauseAll();
        for (String id : runs.ids()) finish(ModelSpec.byId(id), TIME_LIMIT);
    }

    @Override
    public synchronized void onDestroy() {
        releaseLocks();
        super.onDestroy();
    }

    /** This model's download has ended. The last one ends the service, unless another start is on its way. */
    private synchronized void finish(ModelSpec model, String finalText) {
        if (!runs.end(model.id)) return;
        if (finalText != null) nm.notify(model.id, NOTIFICATION_ID + 1, build(model.label, finalText, -1, false));
        if (!runs.none()) {
            nm.notify(NOTIFICATION_ID, progress());
            if (!runs.working()) releaseWakeLock();
            return;
        }
        releaseLocks();
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE); else stopForeground(true);
        stopSelf(lastStartId);
    }

    /** Keeps the phone awake while a download is at work, and lets it sleep while all of them wait for the network. */
    private synchronized void awake(ModelSpec model, boolean waiting) {
        runs.waiting(model.id, waiting);
        if (runs.working()) acquireLocks(); else releaseWakeLock();
    }

    private Notification progress() {
        return build(runs.title(), runs.text(), Math.max(0, runs.pct()), runs.pct() < 0);
    }

    private Notification build(String title, String text, int pct, boolean indeterminate) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        Intent open = new Intent(this, ChatActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        b.setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(text)
                .setOnlyAlertOnce(true)
                .setContentIntent(PendingIntent.getActivity(this, 0, open, PendingIntent.FLAG_IMMUTABLE));
        if (pct >= 0) {
            b.setOngoing(true).setProgress(100, pct, indeterminate);
            Intent p = new Intent(this, DownloadService.class).setAction(ACTION_PAUSE);
            b.addAction(new Notification.Action.Builder(null, "Pause",
                    PendingIntent.getService(this, 1, p, PendingIntent.FLAG_IMMUTABLE)).build());
        } else {
            b.setSmallIcon(android.R.drawable.stat_sys_download_done).setAutoCancel(true);
        }
        return b.build();
    }

    private void acquireLocks() {
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null && wifiLock == null) {
                // Keeps Wi-Fi from dozing on older Android; from Android 14 the foreground service
                // and the wake lock are what keep the download going with the screen off.
                @SuppressWarnings("deprecation")
                int mode = WifiManager.WIFI_MODE_FULL_HIGH_PERF;
                wifiLock = wm.createWifiLock(mode, "tf:model-download");
                wifiLock.setReferenceCounted(false);
                wifiLock.acquire();
            }
        } catch (Exception ignored) {
        }
        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
        if (pm != null && wakeLock == null) {
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "tf:model-download");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire(8L * 60 * 60 * 1000); // released on finish; the timeout is only a backstop
        }
    }

    private void releaseLocks() {
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        wifiLock = null;
        releaseWakeLock();
    }

    private void releaseWakeLock() {
        if (wakeLock != null && wakeLock.isHeld()) wakeLock.release();
        wakeLock = null;
    }
}
