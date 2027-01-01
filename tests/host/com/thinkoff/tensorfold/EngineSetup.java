package com.thinkoff.tensorfold;

import android.content.Context;

/** ConnectServerTest's stand-in: keeps what the engine would have been told. ImageModelsTest compiles with it too. */
final class EngineSetup {
    static final int MAX_CTX = 4096, REPLY_ROOM = 2048, MAX_REPLY = 768;
    static ChatOptions connectOptions(Context c, boolean coder) { return ChatOptions.read(prefs(c), coder); }
    static boolean coderMode(Context c) { return false; }
    static String effort(Context c, boolean coder) { return "off"; }
    static String gpuGateMessage(Context c) { return "GPU validation required"; }
    static int replyLimit(Context c, int asked) { return Math.min(asked, MAX_REPLY); }
    static int contextTokens(Context c) { return MAX_CTX; }
    static int promptBudget(Context c, int reply) { return promptBudget(reply); }
    static void apply(Context c, boolean fast, int max, ChatOptions options) { apply(c, fast, max); }

    static android.content.SharedPreferences prefs(Context c) {
        Class<?> type = android.content.SharedPreferences.class;
        return (android.content.SharedPreferences) java.lang.reflect.Proxy.newProxyInstance(
                type.getClassLoader(), new Class<?>[]{ type }, (proxy, method, args) -> {
                    if (method.getName().startsWith("get") && args != null && args.length == 2) return args[1];
                    throw new UnsupportedOperationException(method.getName());
                });
    }
    static volatile int limit;

    static String modelPath(Context c) { return System.getProperty("java.io.tmpdir"); }
    static boolean gpuChecked(Context c) { return true; }
    static boolean fastModeOn(Context c) { return true; }
    static void apply(Context c, boolean fastMode, int maxTokens) { limit = maxTokens; }
    /** As in the app. */
    static int promptBudget(int replyTokens) { return Math.min(1792, MAX_CTX - Math.min(replyTokens, REPLY_ROOM)) - 64; }
    static void deletePack(Context c, ModelSpec m) { }
}
