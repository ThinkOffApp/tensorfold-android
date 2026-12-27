package com.thinkoff.tensorfold;

import java.util.ArrayDeque;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.Condition;
import java.util.concurrent.locks.ReentrantLock;

/**
 * The native engine. One generation at a time in the whole process: the in-app chat jumps ahead of waiting
 * Connect callers, while Connect callers wait fairly in a bounded FIFO queue.
 */
final class EngineBridge {
    interface Stream { void token(byte[] text); }

    interface PreRun {
        /** Runs after acquiring the engine turn. Returns model path to execute, or null to abort cleanly. */
        String prepare();
    }

    interface WaitPoll {
        /** Called outside LOCK while waiting in queue. Return false if the caller disconnected. */
        boolean alive();
    }

    interface NativeHooks {
        boolean ready();
        void generate(String model, byte[] messages, Stream stream);
        void stop();
    }

    /** Optional host-test seam; null in production. */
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
    private static final ReentrantLock LOCK = new ReentrantLock();
    private static final Condition TURN = LOCK.newCondition();
    static final int MAX_QUEUE = 8;
    private static boolean busy;
    private static int chatWaiters;
    private static final ArrayDeque<Object> connectQueue = new ArrayDeque<>();
    private static long runSeq;
    private static long activeRunId;   // 0 idle, < 0 in-app chat, > 0 Connect
    private static long stoppedRunId;  // set by stopRun() so run() never retries a stopped Connect run

    static boolean ready() {
        NativeHooks h = hooks;
        return h != null ? h.ready() : loaded;
    }

    static void generate(String model, String prompt, Stream stream) {
        generate(model, prompt, null, stream);
    }

    /**
     * setup runs while owning the engine turn, just before the engine starts: the engine reads its switches
     * (reply length, fast mode, driver test flags) at the start of each run, and the chat and connected apps
     * may want different ones. In-app chat waits ahead of queued Connect callers; pressing Stop frees a
     * waiting chat turn immediately without cancelling an active Connect run.
     */
    static void generate(String model, String prompt, Runnable setup, Stream stream) {
        if (!ready()) throw new IllegalStateException("Native engine unavailable");
        // Stop pressed while this run waited for the turn: the engine clears its stop flag when a run begins, so that
        // Stop would be lost and the run would go ahead (codexmb, 18 Dec 2026, a tester: "stop button does not work").
        int asked = stops.get();
        long id;
        LOCK.lock();
        try {
            if (busy) {
                chatWaiters++;
                try {
                    while (busy && stops.get() == asked) TURN.awaitUninterruptibly();
                } finally {
                    chatWaiters--;
                }
            }
            if (stops.get() != asked) {
                TURN.signalAll();
                return;
            }
            busy = true;
            id = -++runSeq;
            activeRunId = id;
            stoppedRunId = 0;
        } finally {
            LOCK.unlock();
        }
        try {
            if (setup != null) setup.run();
            run(model, asMessages(prompt).getBytes(java.nio.charset.StandardCharsets.UTF_8), stream, id, asked);
        } finally {
            LOCK.lock();
            try {
                if (activeRunId == id) activeRunId = 0;
                busy = false;
                TURN.signalAll();
            } finally {
                LOCK.unlock();
            }
        }
    }

    /**
     * Waits fairly in a bounded FIFO queue (up to MAX_QUEUE waiting Connect callers) behind any in-app chat turn.
     * Re-checks caller liveness via waitPoll while queued and runs preRun.prepare() only after acquiring the turn.
     * Records this run's ID in runIdOut so stopRun() cancels only this run. Returns false when the queue is full,
     * the caller disconnected, or preRun returned null.
     */
    static boolean generateQueued(
            String prompt, PreRun preRun, Stream stream, Runnable cleanup,
            WaitPoll waitPoll, AtomicBoolean cancelled, AtomicLong runIdOut) {
        if (!ready()) throw new IllegalStateException("Native engine unavailable");
        long id;
        LOCK.lock();
        try {
            if (busy || chatWaiters > 0 || !connectQueue.isEmpty()) {
                if (connectQueue.size() >= MAX_QUEUE) return false;
                Object ticket = new Object();
                connectQueue.addLast(ticket);
                try {
                    while (busy || chatWaiters > 0 || connectQueue.peekFirst() != ticket) {
                        if (cancelled != null && cancelled.get()) return false;
                        try {
                            TURN.await(500, TimeUnit.MILLISECONDS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return false;
                        }
                        if (cancelled != null && cancelled.get()) return false;
                        if (waitPoll != null && (busy || chatWaiters > 0 || connectQueue.peekFirst() != ticket)) {
                            LOCK.unlock();
                            boolean ok;
                            try {
                                ok = waitPoll.alive();
                            } finally {
                                LOCK.lock();
                            }
                            if (!ok || (cancelled != null && cancelled.get())) return false;
                        }
                    }
                } finally {
                    connectQueue.remove(ticket);
                    TURN.signalAll();
                }
            }
            if (cancelled != null && cancelled.get()) {
                TURN.signalAll();
                return false;
            }
            busy = true;
            id = ++runSeq;
            activeRunId = id;
            stoppedRunId = 0;
            if (runIdOut != null) runIdOut.set(id);
        } finally {
            LOCK.unlock();
        }
        try {
            String model = preRun != null ? preRun.prepare() : null;
            if (model == null) return false;
            run(model, asMessages(prompt).getBytes(java.nio.charset.StandardCharsets.UTF_8), stream, id, 0);
            return true;
        } finally {
            // Disarm this request's disconnect handler before another caller can own the engine.
            try {
                if (cleanup != null) cleanup.run();
            } finally {
                LOCK.lock();
                try {
                    if (activeRunId == id) activeRunId = 0;
                    if (runIdOut != null) runIdOut.compareAndSet(id, 0);
                    busy = false;
                    TURN.signalAll();
                } finally {
                    LOCK.unlock();
                }
            }
        }
    }

    /** Stops only the specified Connect run if it is still active; never cancels a chat turn or another caller. */
    static void stopRun(long runId) {
        boolean match;
        LOCK.lock();
        try {
            match = runId > 0 && activeRunId == runId;
            if (match) stoppedRunId = runId;
        } finally {
            LOCK.unlock();
        }
        if (match && ready()) callStop();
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

    private static final AtomicInteger stops = new AtomicInteger();

    private static void callGenerate(String model, byte[] messages, Stream stream) {
        NativeHooks h = hooks;
        if (h != null) h.generate(model, messages, stream);
        else generateNative(model, messages, stream);
    }

    private static void callStop() {
        NativeHooks h = hooks;
        if (h != null) h.stop();
        else stopNative();
    }

    /**
     * Android can cut the engine's link to the phone's AI chip or GPU while the app is in the background
     * (HmxGemmFailed with "Broken pipe", Fold8, 17 Dec 2026). The engine then drops everything and loads again on
     * the next run, so a run that lost the link before writing anything is run once more instead of shown as an error.
     */
    private static void run(String model, byte[] messages, Stream stream, long runId, int stopsBefore) {
        LostLink lost = new LostLink();
        try {
            callGenerate(model, messages, text -> { if (!lost.holds(text)) stream.token(text); });
        } catch (IllegalStateException e) {
            boolean wasStopped;
            LOCK.lock();
            try {
                wasStopped = runId < 0 ? (stops.get() != stopsBefore) : (stoppedRunId == runId);
            } finally {
                LOCK.unlock();
            }
            if (!lost.again() || wasStopped) throw e;
            android.util.Log.w("TensorFold", "engine link lost (" + lost.name() + "), running once more");
            callGenerate(model, messages, stream);
        }
    }

    static void stop() {
        boolean stopActiveChat;
        LOCK.lock();
        try {
            stops.incrementAndGet();
            stopActiveChat = activeRunId < 0;
            TURN.signalAll();
        } finally {
            LOCK.unlock();
        }
        if (stopActiveChat && ready()) callStop();
    }
    static void reset() { if (loaded) resetNative(); }

    private static native void generateNative(String model, byte[] prompt, Stream stream);
    private static native void stopNative();
    private static native void resetNative();
}
