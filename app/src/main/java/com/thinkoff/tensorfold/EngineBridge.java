package com.thinkoff.tensorfold;

/**
 * The native engine. One generation at a time in the whole process: the app's own chat goes ahead, the callers of
 * Connect (ConnectServer) wait in line behind it (see EngineRuns).
 */
final class EngineBridge {
    interface Stream { void token(byte[] text); }

    interface NativeHooks {
        boolean ready();
        void generate(String model, byte[] messages, Stream stream);
        void stop();
    }

    /** A pretend engine for the tests on the computer; null in the app. */
    static volatile NativeHooks hooks;

    private static final boolean loaded;
    /** Debug builds send the engine's stderr (its error lines) to the app cache, readable with run-as. */
    private static boolean redirected;

    static synchronized void redirectStderrForDebug(android.content.Context context) {
        if (redirected || (context.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0) return;
        java.io.File file = new java.io.File(context.getCacheDir(), "engine-stderr.log");
        // Keep only this debug session. dup2 owns descriptor 2 after the source stream closes.
        try (java.io.FileOutputStream log = new java.io.FileOutputStream(file)) {
            android.system.Os.dup2(log.getFD(), 2);
            redirected = true;
        } catch (java.io.IOException | android.system.ErrnoException | SecurityException ignored) {
            // Diagnostics must not prevent startup.
        }
    }

    static {
        boolean ok = false;
        try {
            System.loadLibrary("tensorfold_chat");
            ok = true;
        } catch (UnsatisfiedLinkError e) {
            ok = false;
        }
        loaded = ok;
    }
    /** Package-visible for the chat screen's chatTurn and the tests. */
    static final EngineRuns RUNS = new EngineRuns(new EngineRuns.Native() {
        @Override public void generate(String model, byte[] messages, Stream stream) {
            NativeHooks h = hooks;
            if (h != null) h.generate(model, messages, stream);
            else generateNative(model, messages, stream);
        }
        @Override public void stop() {
            NativeHooks h = hooks;
            if (h != null) h.stop();
            else if (loaded) stopNative();
        }
        @Override public boolean unload() {
            try {
                return loaded && unloadNative();
            } catch (UnsatisfiedLinkError oldBridge) {
                return false;
            }
        }
        @Override public void linkLost(String name) {
            android.util.Log.w("TensorFold", "engine link lost (" + name + "), running once more");
        }
    });

    static boolean ready() {
        NativeHooks h = hooks;
        return h != null ? h.ready() : loaded;
    }

    /** A run has the engine now: the next one waits. */
    static boolean busy() { return RUNS.busy(); }

    /** See EngineRuns.deletedWhileOpen. */
    static boolean deletedWhileOpen(String model, long bytes) { return RUNS.deletedWhileOpen(model, bytes); }

    /** Bytes of deleted model files that Android gives back when the app is closed fully, or another model has run. */
    static long heldBytes() { return RUNS.heldBytes(); }

    static void generate(String model, String prompt, Stream stream) {
        generate(model, prompt, null, stream);
    }

    static void generate(String model, String prompt, Runnable setup, Stream stream) {
        generate(new EngineRuns.Run(), model, prompt, setup, stream);
    }

    /**
     * setup runs while holding the lock, just before the engine starts: the engine reads its switches (reply length,
     * fast mode) at the start of each run, and the chat and connected apps may want different ones.
     */
    static void generate(EngineRuns.Run run, String model, String prompt, Runnable setup, Stream stream) {
        generate(run, model, prompt, setup, stream, null);
    }

    /** cleanup runs after setup in any case, before anyone else can have the engine. */
    static void generate(EngineRuns.Run run, String model, String prompt, Runnable setup, Stream stream, Runnable cleanup) {
        if (!ready()) throw new IllegalStateException("Native engine unavailable");
        RUNS.generate(run, true, model, utf8(prompt), setup, stream, cleanup);
    }

    /** Group mode and Talk in room: false at once while the chat has the engine; waits a moment for a connected app's run. */
    static boolean tryGenerate(String model, String prompt, Runnable setup, Stream stream) {
        if (!ready()) throw new IllegalStateException("Native engine unavailable");
        return RUNS.generate(new EngineRuns.Run(), false, model, utf8(prompt), setup, stream);
    }

    /** For Connect: waits in line, see EngineRuns.generateQueued. */
    static boolean generateQueued(EngineRuns.Place place, boolean keep, EngineRuns.Run run, String prompt,
                                  EngineRuns.PreRun before, Stream stream, Runnable cleanup, EngineRuns.WaitPoll poll) {
        if (!ready()) throw new IllegalStateException("Native engine unavailable");
        return RUNS.generateQueued(place, keep, run, utf8(prompt), before, stream, cleanup, poll);
    }

    /** Gives up a place in line that was kept. */
    static void leave(EngineRuns.Place place) { RUNS.leave(place); }

    private static byte[] utf8(String prompt) {
        return asMessages(prompt).getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    /**
     * The engine takes a JSON list of chat messages; Room talk and Face to face wrote raw ChatML
     * ("<|im_start|>system ... <|im_end|>"), which the engine refused (VK_CHAT_TEMPLATE_ERROR, Fold8 CLI, 16 Dec 2026).
     * Raw ChatML becomes a message list here; anything else passes through.
     */
    static String asMessages(String prompt) {
        if (prompt == null || !prompt.startsWith("<|im_start|>")) return prompt;
        org.json.JSONArray out = new org.json.JSONArray();
        for (String part : prompt.split("<\\|im_start\\|>")) {
            if (part.isEmpty()) continue;
            int nl = part.indexOf('\n');
            if (nl < 0) continue;
            String role = part.substring(0, nl).trim();
            String body = part.substring(nl + 1);
            int end = body.indexOf("<|im_end|>");
            if (end < 0) continue;  // the open assistant turn at the end
            try {
                out.put(new org.json.JSONObject().put("role", role).put("content", body.substring(0, end).trim()));
            } catch (org.json.JSONException ignored) {
            }
        }
        return out.toString();
    }

    /** The person's Stop: ends the app's own run that writes and every one that waits, never a Connect caller's. */
    static void stop() { RUNS.stop(); }

    /** Ends this one run, written or still waiting, and no other. */
    static void cancel(EngineRuns.Run run) { RUNS.cancel(run); }

    static void reset() { if (loaded) resetNative(); }

    /** Whether this engine can give most of its cache back while it stays open. */
    static boolean canGiveMemoryBack() { return loaded && canGiveMemoryBackNative(); }

    /** on: give most of the cache back now, or at the next word of a running answer. off: the next answer takes it again. */
    static void background(boolean on) {
        if (!loaded) return;
        long t = android.os.SystemClock.elapsedRealtime();
        backgroundNative(on);
        android.util.Log.i("TensorFold", (on ? "memory: asked to give back, " : "memory: may be large again, ") + (android.os.SystemClock.elapsedRealtime() - t) + " ms");
    }


    private static native void generateNative(String model, byte[] prompt, Stream stream);
    private static native void stopNative();
    static void trimIdle() {
        if (loaded && !busy()) {
            try { trimIdleNative(); } catch (UnsatisfiedLinkError oldEngine) { }
        }
    }

    private static native void trimIdleNative();
    private static native void resetNative();
    private static native boolean unloadNative();
    private static native boolean canGiveMemoryBackNative();
    private static native void backgroundNative(boolean on);
}
