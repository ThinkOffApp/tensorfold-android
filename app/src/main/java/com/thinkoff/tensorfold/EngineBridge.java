package com.thinkoff.tensorfold;

import java.util.concurrent.locks.ReentrantLock;

/**
 * The native engine. One generation at a time in the whole process: the chat waits for the lock, a connected app
 * (ConnectServer) only tries it and answers "busy" when the chat or another app holds it.
 */
final class EngineBridge {
    interface Stream { void token(byte[] text); }

    private static final boolean loaded;
    private static java.io.FileDescriptor saved;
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
        try {
            System.loadLibrary("tensorfold_chat");
            ok = true;
        } catch (UnsatisfiedLinkError e) {
            ok = false;
        }
        loaded = ok;
    }
    private static final ReentrantLock LOCK = new ReentrantLock();

    static boolean ready() { return loaded; }

    static void generate(String model, String prompt, Stream stream) {
        generate(model, prompt, null, stream);
    }

    /**
     * setup runs while holding the lock, just before the engine starts: the engine reads its switches (reply length,
     * fast mode) at the start of each run, and the chat and connected apps may want different ones.
     */
    static void generate(String model, String prompt, Runnable setup, Stream stream) {
        if (!loaded) throw new IllegalStateException("Native engine unavailable");
        LOCK.lock();
        try {
            if (setup != null) setup.run();
            run(model, asMessages(prompt).getBytes(java.nio.charset.StandardCharsets.UTF_8), stream);
        } finally {
            LOCK.unlock();
        }
    }

    /** Like generate, but returns false at once when another generation is running. */
    static boolean tryGenerate(String model, String prompt, Runnable setup, Stream stream) {
        if (!loaded) throw new IllegalStateException("Native engine unavailable");
        if (!LOCK.tryLock()) return false;
        try {
            if (setup != null) setup.run();
            run(model, asMessages(prompt).getBytes(java.nio.charset.StandardCharsets.UTF_8), stream);
            return true;
        } finally {
            LOCK.unlock();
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

    private static volatile int stops;

    /**
     * Android can cut the engine's link to the phone's AI chip or GPU while the app is in the background
     * (HmxGemmFailed with "Broken pipe", Fold8, 17 Dec 2026). The engine then drops everything and loads again on
     * the next run, so a run that lost the link before writing anything is run once more instead of shown as an error.
     */
    private static void run(String model, byte[] messages, Stream stream) {
        int before = stops;
        LostLink lost = new LostLink();
        try {
            generateNative(model, messages, text -> { if (!lost.holds(text)) stream.token(text); });
        } catch (IllegalStateException e) {
            if (!lost.again() || stops != before) throw e;
            android.util.Log.w("TensorFold", "engine link lost (" + lost.name() + "), running once more");
            generateNative(model, messages, stream);
        }
    }

    static void stop() {
        stops++;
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
                        android.util.Log.i("TensorFold", "Expert trim bytes=" + freed + " remainingMiB=" + (m.availMem >> 20));
                        if (!LabMemory.pressured(m.availMem >> 20, m.threshold >> 20, m.lowMemory)) return;
                    }
                    // Unsupported, already trimmed, or still under pressure.
                    EngineSetup.reduceAutomaticCache();
                    resetNative();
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

    static void reset() {
        if (!loaded) return;
        LOCK.lock();
        try { resetNative(); }
        finally { LOCK.unlock(); }
    }

    private static native void generateNative(String model, byte[] prompt, Stream stream);
    private static native void stopNative();
    private static native void resetNative();
}
