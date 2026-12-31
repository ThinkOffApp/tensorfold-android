package com.thinkoff.tensorfold;

import android.content.Context;

/** ConnectServerTest's stand-in: keeps what the engine would have been told. ImageModelsTest compiles with it too. */
final class EngineSetup {
    static final int MAX_CTX = 4096, REPLY_ROOM = 2048;
    static volatile int limit;

    static String modelPath(Context c) { return System.getProperty("java.io.tmpdir"); }
    static boolean gpuChecked(Context c) { return true; }
    static boolean fastModeOn(Context c) { return true; }
    static int connectMaxCtx(Context c) { return MAX_CTX; }
    static void apply(Context c, boolean fastMode, int maxTokens) { limit = maxTokens; }
    static void apply(Context c, boolean fastMode, int maxTokens, int maxCtx) { apply(c, fastMode, maxTokens); }
    /** As in the app. */
    static int promptBudget(int replyTokens) { return Math.min(1792, MAX_CTX - Math.min(replyTokens, REPLY_ROOM)) - 64; }
    static void deletePack(Context c, ModelSpec m) { }
}
