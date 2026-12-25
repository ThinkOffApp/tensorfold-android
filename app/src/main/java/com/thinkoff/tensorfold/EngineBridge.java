package com.thinkoff.tensorfold;

import java.util.concurrent.locks.ReentrantLock;

/**
 * The native engine. One generation at a time in the whole process: the chat waits for the lock, a connected app
 * (ConnectServer) only tries it and answers "busy" when the chat or another app holds it.
 */
final class EngineBridge {
    interface Stream { void token(byte[] text); }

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
    private static final ReentrantLock LOCK = new ReentrantLock(true);
    static final int MAX_QUEUE = 8;
    private static final java.util.concurrent.atomic.AtomicInteger WAITING = new java.util.concurrent.atomic.AtomicInteger();
    private static final java.util.concurrent.atomic.AtomicLong RUN_SEQ = new java.util.concurrent.atomic.AtomicLong();
    private static volatile long activeRunId;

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
        // Stop pressed while this run waited for the lock: the engine clears its stop flag when a run begins, so that
        // Stop would be lost and the run would go ahead (codexmb, 18 Dec 2026, a tester: "stop button does not work").
        int asked = stops.get();
        LOCK.lock();
        try {
            if (stops.get() != asked) return;
            if (setup != null) setup.run();
            run(model, asMessages(prompt).getBytes(java.nio.charset.StandardCharsets.UTF_8), stream);
        } finally {
            LOCK.unlock();
        }
    }

    /** Like generate, but returns false at once when another generation is running. */
    static boolean tryGenerate(String model, String prompt, Runnable setup, Stream stream, Runnable cleanup) {
        if (!loaded) throw new IllegalStateException("Native engine unavailable");
        if (!LOCK.tryLock()) return false;
        try {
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
     * Waits fairly in a bounded FIFO queue (up to MAX_QUEUE waiting callers) for the engine lock.
     * Records this run's ID into runIdOut (if non-null) so stopRun() cancels only this run without
     * touching a waiting in-app chat turn. Returns false when the queue is full or cancelled while waiting.
     */
    static boolean generateQueued(
            String model, String prompt, Runnable setup, Stream stream, Runnable cleanup,
            java.util.concurrent.atomic.AtomicBoolean cancelled,
            java.util.concurrent.atomic.AtomicLong runIdOut) {
        if (!loaded) throw new IllegalStateException("Native engine unavailable");
        if (!LOCK.tryLock()) {
            if (WAITING.incrementAndGet() > MAX_QUEUE) {
                WAITING.decrementAndGet();
                return false;
            }
            try {
                LOCK.lockInterruptibly();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } finally {
                WAITING.decrementAndGet();
            }
        }
        long id = 0;
        try {
            if (cancelled != null && cancelled.get()) return false;
            id = RUN_SEQ.incrementAndGet();
            activeRunId = id;
            if (runIdOut != null) runIdOut.set(id);
            if (setup != null) setup.run();
            run(model, asMessages(prompt).getBytes(java.nio.charset.StandardCharsets.UTF_8), stream);
            return true;
        } finally {
            if (id != 0 && activeRunId == id) activeRunId = 0;
            if (runIdOut != null && id != 0) runIdOut.compareAndSet(id, 0);
            // Disarm this request's disconnect handler before another caller can own the engine.
            try {
                if (cleanup != null) cleanup.run();
            } finally {
                LOCK.unlock();
            }
        }
    }

    /** Stops only the specified Connect run if it is still active; does not cancel a waiting chat turn. */
    static void stopRun(long runId) {
        if (runId != 0 && activeRunId == runId && loaded) stopNative();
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
        int before = stops.get();
        LostLink lost = new LostLink();
        try {
            generateNative(model, messages, text -> { if (!lost.holds(text)) stream.token(text); });
        } catch (IllegalStateException e) {
            if (!lost.again() || stops.get() != before) throw e;
            android.util.Log.w("TensorFold", "engine link lost (" + lost.name() + "), running once more");
            generateNative(model, messages, stream);
        }
    }

    static void stop() {
        stops.incrementAndGet();
        if (loaded) stopNative();
    }
    static void reset() { if (loaded) resetNative(); }

    private static native void generateNative(String model, byte[] prompt, Stream stream);
    private static native void stopNative();
    private static native void resetNative();
}
