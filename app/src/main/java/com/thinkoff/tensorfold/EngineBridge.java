package com.thinkoff.tensorfold;

/**
 * The native engine. One generation at a time in the whole process: the app's own chat goes ahead, the callers of
 * Connect (ConnectServer) wait in line behind it (see EngineRuns).
 */
final class EngineBridge {
    static final int KV_FORMAT_VERSION = 2;
    // Identity is per generation. All reads and writes of liveKv are under the EngineRuns lease.
    private static ChatCheckpoint liveKv;
    interface Stream { void token(byte[] text); }

    interface NativeHooks {
        boolean ready();
        void generate(String model, byte[] messages, Stream stream);
        void stop();
    }

    /** A pretend engine for the tests on the computer; null in the app. */
    static volatile NativeHooks hooks;

    private static final boolean loaded;
    private static final String loadError;
    private static final UnsatisfiedLinkError loadFailure;
    private static java.io.FileDescriptor saved;
    /** Debug builds send the engine's stderr to the cache once, readable with run-as. */
    private static boolean redirected;

    static synchronized void redirectStderrForDebug(android.content.Context context) {
        if (redirected || (context.getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) == 0) return;
        java.io.File file = new java.io.File(context.getCacheDir(), "engine-stderr.log");
        try (java.io.FileOutputStream log = new java.io.FileOutputStream(file)) {
            android.system.Os.dup2(log.getFD(), 2);
            redirected = true;
        } catch (java.io.IOException | android.system.ErrnoException | SecurityException failure) {
            // Diagnostics must not prevent startup, but retain the reason for a failed redirect.
            android.util.Log.w("TensorFold", "Unable to redirect native engine diagnostics", failure);
        }
    }

    static synchronized void diagnostics(android.content.Context context, boolean on) {
        if (on == (saved != null)) return;
        try {
            if (!on) {
                android.system.Os.dup2(saved, 2);
                android.system.Os.close(saved);
                saved = null;
                return;
            }
            try (java.io.FileOutputStream stream = new java.io.FileOutputStream(
                    new java.io.File(context.getCacheDir(), "engine-stderr.log"), true)) {
                java.io.FileDescriptor original = android.system.Os.dup(java.io.FileDescriptor.err);
                try {
                    android.system.Os.dup2(stream.getFD(), 2);
                    saved = original;
                } finally {
                    if (saved == null) android.system.Os.close(original);
                }
            }
        } catch (Exception e) {
            android.util.Log.w("LocalFrontier", "Unable to switch engine diagnostics", e);
        }
    }

    static {
        boolean ok = false;
        UnsatisfiedLinkError failure = null;
        try {
            System.loadLibrary("tensorfold_chat");
            System.loadLibrary("tensorfold_vulkan");
            ok = true;
        } catch (UnsatisfiedLinkError e) {
            failure = e;
        }
        loadError = failure == null ? null : failure.toString();
        loadFailure = failure;
        loaded = ok;
    }
    /** Package-visible for the chat screen's chatTurn and the tests. */
    static final EngineRuns RUNS = new EngineRuns(new EngineRuns.Native() {
        @Override public void generate(String model, byte[] messages, Stream stream) {
            NativeHooks h = hooks;
            if (h != null) h.generate(model, messages, stream);
            else {
                liveKv = null;
                dispatchNative(model, messages, stream);
            }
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

    // Cancellation belongs to a request, even while Callo or the Java lock is waiting.
    private static final Object dispatch = new Object();
    private static final ThreadLocal<CalloTurn.Signal> scope = new ThreadLocal<>();
    private static String activeModel;
    static long offer(String model,byte[] wire){
        synchronized(dispatch){
            return model!=null && model.equals(activeModel)?LabProfile.offer(wire):0;
        }
    }
    static CalloTurn.Signal current(){ return scope.get(); }
    static void bind(CalloTurn.Signal signal){
        if(signal==null)scope.remove();else scope.set(signal);
    }
    static void cancel(CalloTurn.Signal signal) {
        if (signal == null) return;
        signal.cancelled = true;
        RUNS.cancel(signal.active);
    }
    private static void check(){
        if(current()!=null && current().is_set())throw new java.util.concurrent.CancellationException();
    }
    static String loadError() { return loadError; }
    static void reportLoadFailure() {
        if (loadFailure != null) android.util.Log.e("TensorFold", "Native engine library load failed", loadFailure);
    }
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
    private static final ThreadLocal<ChatCheckpoint> pending = new ThreadLocal<>();

    static void generateChat(EngineRuns.Run run, String model, String prompt, Runnable setup,
                             Stream stream, ChatCheckpoint checkpoint) {
        pending.set(checkpoint);
        try {
            generate(run, model, prompt, setup, stream, () -> {
                if (!run.cut()) liveKv = checkpoint;
            });
        } finally {
            pending.remove();
        }
    }

    static void generate(EngineRuns.Run run, String model, String prompt, Runnable setup, Stream stream) {
        generate(run, model, prompt, setup, stream, null);
    }

    /** cleanup runs after setup in any case, before anyone else can have the engine. */
    static void generate(EngineRuns.Run run, String model, String prompt, Runnable setup, Stream stream, Runnable cleanup) {
        if (!ready()) throw new IllegalStateException("Native engine unavailable");
        CalloTurn.Signal signal = current();
        if (signal != null) signal.active = run;
        try {
            check();
            RUNS.generate(run, true, model, utf8(prompt), setup, stream, cleanup);
        } finally {
            if (signal != null) signal.active = null;
        }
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

    static final class PromptTooLong extends IllegalArgumentException {
        PromptTooLong(String count) {
            super("The rendered prompt needs " + count + " tokens. Shorten the latest turn or increase the input budget.");
        }
    }

    private static void dispatchNative(String model,byte[] messages,Stream stream){
        CalloTurn.Signal active=current();
        synchronized(dispatch){
            check();
            LabProfile.arm();
            activeModel=model;
        }
        try{
            ChatCheckpoint checkpoint = pending.get();
            pending.remove();
            if (checkpoint != null && checkpoint.restore != null)
                queueKvNative(checkpoint.restore.getAbsolutePath());
            while (true) {
                try {
                    generateNative(model, messages, bytes -> {
                        if (active == null || !active.is_set()) stream.token(bytes);
                    });
                    break;
                } catch (PromptTooLong overflow) {
                    check();
                    try {
                        org.json.JSONArray trimmed = ChatContext.trimOldest(new org.json.JSONArray(
                                new String(messages, java.nio.charset.StandardCharsets.UTF_8)));
                        if (trimmed == null) throw overflow;
                        messages = trimmed.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
                    } catch (org.json.JSONException malformed) {
                        overflow.addSuppressed(malformed);
                        throw overflow;
                    }
                }
            }
        }finally{
            synchronized(dispatch){activeModel=null;}
        }
        check();
    }

    static void finishOutput() { RUNS.finishOutput(); }

    private static final java.util.concurrent.atomic.AtomicBoolean releasing =
            new java.util.concurrent.atomic.AtomicBoolean();
    static void releaseUnderPressure(android.app.ActivityManager manager) {
        if (!loaded || !releasing.compareAndSet(false, true)) return;
        new Thread(() -> {
            try (EngineRuns.Maintenance access = RUNS.maintenance(true)) {
                if (!PhoneLab.active.get()) {
                    long freed = -1;
                    try {
                        System.loadLibrary("tensorfold_vulkan");
                        freed = LabProfile.shrinkExperts();
                    } catch (LinkageError unavailable) {
                        android.util.Log.w("TensorFold", "Partial trim unavailable");
                    }
                    if (freed > 0) {
                        // Keep the requested budget unchanged so the next turn can
                        // reuse the reduced engine. Allow driver accounting to settle.
                        android.os.SystemClock.sleep(300);
                        android.app.ActivityManager.MemoryInfo m = new android.app.ActivityManager.MemoryInfo();
                        manager.getMemoryInfo(m);
                        android.util.Log.i("TensorFold", "Cache trim bytes=" + freed + " remainingMiB=" + (m.availMem >> 20));
                        if (!LabMemory.pressured(m.availMem >> 20, m.threshold >> 20, m.lowMemory)) return;
                    }
                    // Unsupported, already trimmed, or still under pressure.
                    EngineSetup.reduceAutomaticCache();
                    resetOwned(access);
                }
            } finally {
                releasing.set(false);
            }
        }, "cache-release").start();
    }
    // The controlled drill never silently substitutes a full reset.
    static long trimExpertsForLab() {
        if (!PhoneLab.active.get()) return -8;
        try (EngineRuns.Maintenance access = RUNS.maintenance(false)) {
            return access == null ? -8 : LabProfile.shrinkExperts();
        }
    }

    static long cleanModels(ModelStore.Cleanup approved, ModelStore.Refresh refresh) throws Exception {
        try (EngineRuns.Maintenance access = RUNS.maintenance(false)) {
            if (access == null) throw new java.io.IOException("The model is in use. Try again when it finishes.");
            if (approved.kind != ModelStore.Kind.ORPHAN) resetOwned(access);
            return ModelStore.execute(approved, refresh);
        }
    }

    private static void resetOwned(EngineRuns.Maintenance access) {
        liveKv = null;
        if (loaded) resetNative();
        access.reset();
    }

    static void reset() {
        try (EngineRuns.Maintenance access = RUNS.maintenance(true)) {
            resetOwned(access);
        }
    }

    static boolean exportKv(java.io.File destination, ChatCheckpoint expected, String chat, String model, String revision) {
        if (!loaded || destination == null) return false;
        try (EngineRuns.Maintenance access = RUNS.maintenance(true)) {
            check();
            if (expected == null || !expected.owns(liveKv, chat, model, revision)) return false;
            return exportKvNative(destination.getAbsolutePath()) == 1;
        }
    }

    static void cancel(EngineRuns.Run run) { RUNS.cancel(run); }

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
    private static native int exportKvNative(String path);
    private static native int queueKvNative(String path);
    private static native boolean unloadNative();
    private static native boolean canGiveMemoryBackNative();
    private static native void backgroundNative(boolean on);
}
