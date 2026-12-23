package com.thinkoff.tensorfold;

import android.app.Activity;

/** This build has no Room talk. */
final class RoomTalkClient {
    interface StatusSink { void onRoomTalkStatus(String status); }

    RoomTalkClient(Activity activity, StatusSink sink) {}

    void refresh() {}

    void destroy() {}
}
