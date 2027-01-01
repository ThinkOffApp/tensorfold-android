package com.thinkoff.tensorfold;

/** An assembly without the optional JNI library has no image entry point in release. */
final class ImageNative {
    interface Progress { void step(int done, int total); }
    static long open(String dir, String kind) { return 0; }
    static int generate(long handle, String prompt, int w, int h, int steps, long seed, String file, String ref, Progress cb) { return -1; }
    static void cancel(long handle) {}
    static void close(long handle) {}
}
