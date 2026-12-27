package com.thinkoff.tensorfold;

import java.util.concurrent.locks.ReentrantLock;

/**
 * The native engine. One generation at a time in the whole process: the chat waits for the lock, a connected app
 * (ConnectServer) only tries it and answers "busy" when the chat or another app holds it.
 */
final class EngineBridge {
    static final int KV_FORMAT_VERSION = 2;
    // Identity is per generation. All reads and writes of liveKv are under LOCK.
    private static ChatCheckpoint liveKv;
    interface Stream { void token(byte[] text); }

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
        } catch (java.io.IOException | android.system.ErrnoException | SecurityException ignored) {
            // Diagnostics must not prevent startup.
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
    private static final ReentrantLock LOCK = new ReentrantLock();

    // Cancellation belongs to a request, even while Callo or the Java lock is waiting.
    private static final Object dispatch = new Object();
    private static final ThreadLocal<CalloTurn.Signal> scope = new ThreadLocal<>();
    private static CalloTurn.Signal owner;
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
    static void cancel(CalloTurn.Signal signal){
        if(signal==null)return;
        synchronized(dispatch){
            signal.cancelled=true;
            if(owner==signal)stop();
        }
    }
    private static void check(){
        if(current()!=null && current().is_set())throw new java.util.concurrent.CancellationException();
    }
    private static void enter(){
        if(current()==null){ LOCK.lock();return; }
        try{
            while(true){
                check();
                if(LOCK.tryLock(50,java.util.concurrent.TimeUnit.MILLISECONDS))return;
            }
        }catch(InterruptedException ex){
            Thread.currentThread().interrupt();
            throw new java.util.concurrent.CancellationException();
        }
    }

    static boolean ready() { return loaded; }
    static String loadError() { return loadError; }
    static void reportLoadFailure() {
        if (loadFailure != null) android.util.Log.e("TensorFold", "Native engine library load failed", loadFailure);
    }

    static void generate(String model, String prompt, Stream stream) {
        generate(model, prompt, null, stream);
    }

    /**
     * setup runs while holding the lock, just before the engine starts: the engine reads its switches (reply length,
     * fast mode) at the start of each run, and the chat and connected apps may want different ones.
     */
    static void generate(String model, String prompt, Runnable setup, Stream stream) {
        generate(model, prompt, setup, stream, null);
    }

    static void generate(String model, String prompt, Runnable setup, Stream stream, ChatCheckpoint checkpoint) {
        if (!loaded) throw new IllegalStateException("Native engine unavailable");
        // Stop pressed while this run waited for the lock: the engine clears its stop flag when a run begins, so that
        // Stop would be lost and the run would go ahead (codexmb, 18 Dec 2026, a tester: "stop button does not work").
        int asked = stops.get();
        enter();
        try {
            check();
            if (stops.get() != asked) return;
            if (setup != null) setup.run();
            byte[] input = asMessages(prompt).getBytes(java.nio.charset.StandardCharsets.UTF_8);
            liveKv = null;
            if (checkpoint != null && checkpoint.restore != null)
                queueKvNative(checkpoint.restore.getAbsolutePath());
            run(model, input, stream);
            if (stops.get() == asked) liveKv = checkpoint;
        } finally {
            LOCK.unlock();
        }
    }

    /** Like generate, but returns false at once when another generation is running. */
    static boolean tryGenerate(String model, String prompt, Runnable setup, Stream stream) {
        return tryGenerate(model, prompt, setup, stream, null);
    }

    static boolean tryGenerate(String model, String prompt, Runnable setup, Stream stream, Runnable cleanup) {
        if (!loaded) throw new IllegalStateException("Native engine unavailable");
        if (!LOCK.tryLock()) return false;
        try {
            check();
            if (setup != null) setup.run();
            run(model, asMessages(prompt).getBytes(java.nio.charset.StandardCharsets.UTF_8), stream);
            return true;
        } finally {
            // Disarm this request's disconnect handler before another caller can own the engine.
            try {
                if (cleanup != null) cleanup.run();
            } finally {
                LOCK.unlock();
            }
        }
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

    private static final java.util.concurrent.atomic.AtomicInteger stops = new java.util.concurrent.atomic.AtomicInteger();

    /**
     * Android can cut the engine's link to the phone's AI chip or GPU while the app is in the background
     * (HmxGemmFailed with "Broken pipe", Fold8, 17 Dec 2026). The engine then drops everything and loads again on
     * the next run, so a run that lost the link before writing anything is run once more instead of shown as an error.
     */
    private static void run(String model, byte[] messages, Stream stream) {
        liveKv = null;
        int before = stops.get();
        LostLink lost = new LostLink();
        try {
            dispatchNative(model, messages, text -> { if (!lost.holds(text)) stream.token(text); });
        } catch (IllegalStateException e) {
            if (!lost.again() || stops.get() != before) throw e;
            android.util.Log.w("TensorFold", "engine link lost (" + lost.name() + "), running once more");
            dispatchNative(model, messages, stream);
        }
    }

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
            owner=active;
            activeModel=model;
        }
        try{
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
                        throw overflow;
                    }
                }
            }
        }finally{
            synchronized(dispatch){owner=null;activeModel=null;}
        }
        check();
    }

    static void stop() {
        stops.incrementAndGet();
        if (loaded) stopNative();
    }
    private static final java.util.concurrent.atomic.AtomicBoolean releasing =
            new java.util.concurrent.atomic.AtomicBoolean();
    static void releaseUnderPressure(android.app.ActivityManager manager) {
        if (!loaded || !releasing.compareAndSet(false, true)) return;
        new Thread(() -> {
            LOCK.lock();
            try {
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
                    liveKv = null; resetNative();
                }
            } finally {
                LOCK.unlock();
                releasing.set(false);
            }
        }, "cache-release").start();
    }
    // The controlled drill never silently substitutes a full reset.
    static long trimExpertsForLab() {
        if (!PhoneLab.active.get() || !LOCK.tryLock()) return -8;
        try { return LabProfile.shrinkExperts(); }
        finally { LOCK.unlock(); }
    }

    static long cleanModels(ModelStore.Cleanup approved, ModelStore.Refresh refresh) throws Exception {
        if (!LOCK.tryLock()) throw new java.io.IOException("The model is in use. Try again when it finishes.");
        try {
            if (approved.kind != ModelStore.Kind.ORPHAN) reset();
            return ModelStore.execute(approved, refresh);
        } finally { LOCK.unlock(); }
    }

    static void reset() {
        if (!loaded) return;
        LOCK.lock();
        try { liveKv = null; resetNative(); }
        finally { LOCK.unlock(); }
    }

    /** Snapshot the live Vulkan KV checkpoint to a private file while holding the engine lock. */
    static boolean exportKv(java.io.File destination, ChatCheckpoint expected, String chat, String model, String revision) {
        if (!loaded || destination == null) return false;
        LOCK.lock();
        try {
            check();
            if (expected == null || !expected.owns(liveKv, chat, model, revision)) return false;
            return exportKvNative(destination.getAbsolutePath()) == 1;
        } finally {
            LOCK.unlock();
        }
    }

    private static native void generateNative(String model, byte[] prompt, Stream stream);
    private static native void stopNative();
    private static native void resetNative();
    private static native int exportKvNative(String path);
    private static native int queueKvNative(String path);
}
