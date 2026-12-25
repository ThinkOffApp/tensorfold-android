package com.thinkoff.tensorfold;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Receives a NewTermux RUN_COMMAND result for {@link NewTermuxBridge}. */
public final class NewTermuxResultReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        NewTermuxBridge.onResult(intent);
    }
}
