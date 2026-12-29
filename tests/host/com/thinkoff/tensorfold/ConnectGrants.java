package com.thinkoff.tensorfold;

/** ConnectServerTest's stand-in: one app with one key, which can be taken away. */
final class ConnectGrants {
    static volatile boolean allowed = true;
    static String packageFor(android.content.Context c, String key) { return allowed && "test".equals(key) ? "app.test" : null; }
}
