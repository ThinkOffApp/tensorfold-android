package com.thinkoff.tensorfold;

import java.nio.charset.StandardCharsets;

/**
 * Native audio generation bridge backed by sa3.cpp (liblfaudio.so).
 * Designed to run inside an isolated process so all model weights and Vulkan
 * buffers return to the OS when the process exits.
 */
public final class AudioNative {
    public static final int OK = 0;
    public static final int CANCELLED = 10;
    public static final int ERR_NOT_LOADED = -1;
    public static final int ERR_INVALID_ARG = -2;
    public static final int ERR_WRITE_WAV = -3;

    public interface Progress {
        void step(int done, int total);
    }

    private static final boolean loaded;
    private static final String loadError;

    static {
        boolean ok = false;
        String err = null;
        try {
            System.loadLibrary("lfaudio");
            ok = true;
        } catch (UnsatisfiedLinkError e) {
            err = e.getMessage();
        }
        loaded = ok;
        loadError = err;
    }

    private AudioNative() {}

    public static boolean ready() {
        return loaded;
    }

    /**
     * Opens an audio generation context for {@code kind} ("sfx"/"small-sfx" or "music"/"small-music")
     * using automatic backend selection (CPU by default on Android until Vulkan output is verified).
     * Returns an opaque native handle or 0 on failure (inspect {@link #lastError()}).
     */
    public static long open(String modelDir, String kind) {
        return open(modelDir, kind, "auto");
    }

    /**
     * Opens an audio generation context with explicit backend selection:
     * {@code "auto"} (CPU default; honors {@code LF_AUDIO_BACKEND}), {@code "cpu"}, or {@code "vulkan"}.
     */
    public static long open(String modelDir, String kind, String backend) {
        if (!loaded || modelDir == null || modelDir.isEmpty() || kind == null || kind.isEmpty()) {
            return 0L;
        }
        String b = (backend == null || backend.isEmpty()) ? "auto" : backend;
        return openNative(modelDir, kind, b);
    }

    /** Returns the active backend for {@code handle} ("vulkan" or "cpu"), or "" if invalid. */
    public static String backend(long handle) {
        if (!loaded || handle == 0L) return "";
        String b = backendNative(handle);
        return b != null ? b : "";
    }

    /**
     * Generates a WAV file of {@code seconds} duration for {@code prompt}.
     * Prompt is passed as real UTF-8 bytes so emoji and non-ASCII text are preserved.
     */
    public static int generate(long handle, String prompt, float seconds, long seed,
                               String outWav, Progress progress) {
        if (!loaded) return ERR_NOT_LOADED;
        if (handle == 0L || prompt == null || prompt.isEmpty()
                || outWav == null || outWav.isEmpty()
                || !(seconds > 0.0f) || seconds > 120.0f) {
            return ERR_INVALID_ARG;
        }
        return generateNative(handle, prompt.getBytes(StandardCharsets.UTF_8),
                seconds, seed, outWav, progress);
    }

    public static void cancel(long handle) {
        if (loaded && handle != 0L) {
            cancelNative(handle);
        }
    }

    public static void close(long handle) {
        if (loaded && handle != 0L) {
            closeNative(handle);
        }
    }

    public static String lastError() {
        if (!loaded) return loadError != null ? loadError : "liblfaudio.so not loaded";
        String err = lastErrorNative();
        return err != null ? err : "";
    }

    private static native long openNative(String modelDir, String kind, String backend);
    private static native String backendNative(long handle);
    private static native int generateNative(long handle, byte[] promptUtf8, float seconds,
                                             long seed, String outWav, Progress progress);
    private static native void cancelNative(long handle);
    private static native void closeNative(long handle);
    private static native String lastErrorNative();
}
