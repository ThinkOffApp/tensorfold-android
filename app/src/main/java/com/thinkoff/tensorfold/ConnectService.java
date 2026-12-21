package com.thinkoff.tensorfold;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;
import android.util.Log;

/** Public binding keeps the loopback API alive. Server Mode commands belong to ServerModeService. */
public final class ConnectService extends Service {
    private final Binder binder = new Binder();
    private ConnectServer server;

    @Override public IBinder onBind(Intent intent) {
        if (server == null) server = ConnectServer.acquire(this);
        // The private foreground service may already have the same port open on all interfaces.
        if (!server.running()) {
            try {
                server.start(false);
            } catch (java.io.IOException e) {
                Log.w("TFConnect", "Could not start the local API", e);
                return null;
            }
        }
        return binder;
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        // Ignore explicit starts, including legacy START and STOP actions. Bound clients keep their binding.
        stopSelf(startId);
        return START_NOT_STICKY;
    }

    @Override public void onDestroy() {
        if (server != null) ConnectServer.release();
        super.onDestroy();
    }
}
