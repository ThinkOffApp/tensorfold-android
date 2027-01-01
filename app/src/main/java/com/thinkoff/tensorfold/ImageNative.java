package com.thinkoff.tensorfold;

import java.nio.charset.StandardCharsets;

/**
 * Native image generation bridge backed by stable-diffusion.cpp (liblfimage.so).
 * Designed to run inside an isolated :imagegen process so all weights and Vulkan
 * buffers return to the OS when the process exits.
 */
public final class ImageNative {
    public static final int OK = 0;
    public static final int CANCELLED = 10;
    public static final int ERR_NOT_LOADED = -1;
    public static final int ERR_INVALID_ARG = -2;
    public static final int ERR_WRITE_PNG = -3;

    public interface Progress {
        void step(int done, int total);
    }

    private static final boolean loaded;
    private static final String loadError;

    static {
        boolean ok = false;
        String err = null;
        try {
            System.loadLibrary("lfimage");
            ok = true;
        } catch (UnsatisfiedLinkError e) {
            err = e.getMessage();
        }
        loaded = ok;
        loadError = err;
    }

    private ImageNative() {}

    public static boolean ready() {
        return loaded;
    }

    public static long open(String modelDir, String kind) {
        if (!loaded || modelDir == null || modelDir.isEmpty() || kind == null || kind.isEmpty()) {
            return 0L;
        }
        return openNative(modelDir, kind);
    }

    public static int generate(long handle, String prompt, int width, int height,
                               int steps, long seed, String outPng, Progress progress) {
        return generate(handle, prompt, width, height, steps, seed, outPng, null, progress);
    }

    public static int generate(long handle, String prompt, int width, int height,
                               int steps, long seed, String outPng, String refPng, Progress progress) {
        if (!loaded) return ERR_NOT_LOADED;
        if (handle == 0L || prompt == null || outPng == null || outPng.isEmpty()
                || width <= 0 || height <= 0) {
            return ERR_INVALID_ARG;
        }
        return generateNative(handle, prompt.getBytes(StandardCharsets.UTF_8),
                width, height, steps, seed, outPng, refPng, progress);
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
        if (!loaded) return loadError != null ? loadError : "liblfimage.so not loaded";
        String err = lastErrorNative();
        return err != null ? err : "";
    }

    private static native long openNative(String modelDir, String kind);
    private static native int generateNative(long handle, byte[] promptUtf8, int width, int height,
                                             int steps, long seed, String outPng, String refPng, Progress progress);
    private static native void cancelNative(long handle);
    private static native void closeNative(long handle);
    private static native String lastErrorNative();
}
