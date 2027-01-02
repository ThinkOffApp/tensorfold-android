package com.thinkoff.tensorfold;

import android.content.Context;
import java.net.InetAddress;

/** ConnectServerTest's stand-in: Server mode is off. */
final class ServerMode {
    static volatile boolean hot;
    static volatile int thermal = -1;
    static volatile long availMem = -1L;
    static boolean on(Context c) { return false; }
    static boolean keyMatches(Context c, String bearer) { return false; }
    static boolean arrivedOnLocalNetwork(Context c, InetAddress local) { return false; }
    static boolean arrivedOnTailscale(Context c, InetAddress remote, InetAddress local) { return false; }
    static boolean tooHot(Context c) { return hot; }
    static int thermalStatus(Context c) { return thermal; }
    static long availableMemoryBytes(Context c) { return availMem; }
}
