package com.thinkoff.tensorfold;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.net.wifi.WifiManager;
import android.os.BatteryManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.util.Log;

import java.util.Locale;

/** Only this non-exported service can start or stop the foreground LAN listener. */
public final class ServerModeService extends Service {
    private static final String TAG = "TFConnect", CHANNEL = "server_mode";
    private static final int NOTIFICATION = 8765;

    /** Why the last start failed, or null: not started yet, listening or stopped. */
    static volatile String problem;

    private ConnectServer server;
    private boolean foreground;
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifi;
    private final BroadcastReceiver power = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            holdLocks(problem == null && charging());
            notifyStatus();
        }
    };

    // The address in the notification follows the phone from one Wi-Fi to the next.
    private final android.net.ConnectivityManager.NetworkCallback network = new android.net.ConnectivityManager.NetworkCallback() {
        @Override public void onLost(android.net.Network n) { later(); }
        @Override public void onLinkPropertiesChanged(android.net.Network n, android.net.LinkProperties p) { later(); }
        private void later() { new android.os.Handler(android.os.Looper.getMainLooper()).post(() -> {
            if (!foreground) return;
            if (problem != null) startServing();   // the port may be free by now
            else notifyStatus();
        }); }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        server = ConnectServer.acquire(this);
        server.onServed = this::notifyStatus;
    }

    private void listen(boolean network) {
        String failed = null;
        try {
            server.start(network);
        } catch (Exception e) {
            Log.w(TAG, "could not start the API: " + e.getMessage());
            failed = ConnectHttp.startProblem(e, ConnectServer.PORT);
        }
        problem = network ? failed : null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        // A null intent is Android restarting the sticky service after it stopped the process.
        String action = intent == null ? ServerMode.ACTION_START : intent.getAction();
        if (ServerMode.ACTION_START.equals(action) && ServerMode.on(this)) {
            startServing();
            return START_STICKY;
        }
        stopServing();
        stopSelf(startId);
        return START_NOT_STICKY;
    }

    private void startServing() {
        if (!foreground) {
            if (Build.VERSION.SDK_INT >= 34) {
                startForeground(NOTIFICATION, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
            } else {
                startForeground(NOTIFICATION, notification());
            }
            foreground = true;
            IntentFilter f = new IntentFilter(Intent.ACTION_POWER_CONNECTED);
            f.addAction(Intent.ACTION_POWER_DISCONNECTED);
            registerReceiver(power, f);
            try {
                getSystemService(android.net.ConnectivityManager.class).registerNetworkCallback(
                        new android.net.NetworkRequest.Builder().build(), network);
            } catch (RuntimeException e) {
                Log.w(TAG, "no network watch: " + e.getMessage());
            }
        }
        ServerMode.key(this);
        listen(true);
        holdLocks(problem == null && charging());
        notifyStatus();
    }

    private void stopServing() {
        if (foreground) {
            try { unregisterReceiver(power); } catch (Exception ignored) { }
            try { getSystemService(android.net.ConnectivityManager.class).unregisterNetworkCallback(network); } catch (RuntimeException ignored) { }
            stopForeground(true);
            foreground = false;
        }
        holdLocks(false);
        problem = null;
        if (server.running()) listen(false);
    }

    /** Plugged in to a charger. Not BatteryManager.isCharging(): that is false once the battery is full, and a
     *  phone left on the charger as a server sits at 100%. */
    private boolean charging() {
        Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        return b != null && b.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
    }

    private void holdLocks(boolean hold) {
        if (hold) {
            if (wake == null) {
                PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
                wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "LocalFrontier:server");
                wake.acquire();
            }
            if (wifi == null) {
                WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
                if (wm != null) {
                    wifi = wm.createWifiLock(Build.VERSION.SDK_INT >= 29 ? WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                            : WifiManager.WIFI_MODE_FULL_HIGH_PERF, "LocalFrontier:server");
                    wifi.acquire();
                }
            }
        } else {
            if (wake != null && wake.isHeld()) wake.release();
            wake = null;
            if (wifi != null && wifi.isHeld()) wifi.release();
            wifi = null;
        }
    }

    private Notification notification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Server mode", NotificationManager.IMPORTANCE_LOW));
        }
        String url = ServerMode.baseUrl(this);
        String failed = problem;
        String text = failed != null ? failed + ". Open LocalFrontier to try again." : (url == null ? "Waiting for Wi-Fi" : url) + " · " + ConnectServer.served + " answered"
                + (ConnectServer.lastTokensPerSecond > 0
                    ? String.format(Locale.ROOT, " · last about %.1f tokens/s", ConnectServer.lastTokensPerSecond) : "")
                + (charging() ? "" : " · on battery: the phone may sleep");
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, ChatActivity.class),
                PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(this, CHANNEL) : new Notification.Builder(this);
        return b.setSmallIcon(android.R.drawable.stat_sys_upload)
                .setContentTitle(failed != null ? "LocalFrontier server mode is not working" : "LocalFrontier server mode is on")
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(open)
                .setOngoing(true)
                .build();
    }

    private void notifyStatus() {
        if (!foreground) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) nm.notify(NOTIFICATION, notification());
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onDestroy() {
        stopServing();
        server.onServed = null;
        ConnectServer.release();
        super.onDestroy();
    }
}
