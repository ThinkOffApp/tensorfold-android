package com.thinkoff.tensorfold;

import java.util.concurrent.locks.ReentrantLock;

/**
 * The native engine. One generation at a time in the whole process: the chat waits for the lock, a connected app
 * (ConnectServer) only tries it and answers "busy" when the chat or another app holds it.
 */
final class EngineBridge {
    interface Stream { void token(byte[] text); }

    private static final boolean loaded;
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
            generateNative(model, prompt.getBytes(java.nio.charset.StandardCharsets.UTF_8), stream);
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
            generateNative(model, prompt.getBytes(java.nio.charset.StandardCharsets.UTF_8), stream);
            return true;
        } finally {
            LOCK.unlock();
        }
    }

    static void stop() { if (loaded) stopNative(); }
    static void reset() { if (loaded) resetNative(); }

    private static native void generateNative(String model, byte[] prompt, Stream stream);
    private static native void stopNative();
    private static native void resetNative();
}
