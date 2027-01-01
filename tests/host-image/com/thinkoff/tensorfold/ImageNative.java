package com.thinkoff.tensorfold;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;

/** Compiled only by the host test script. */
final class ImageNative {
    interface Progress { void step(int done, int total); }
    static String mode, reference;
    static ImageJob job;
    static int cancels, closes;
    static void reset(ImageJob j, String m) { job = j; mode = m; reference = null; cancels = closes = 0; }
    static long open(String dir, String kind) {
        if ("opening".equals(mode)) job.stop();
        return "empty".equals(mode) ? 0 : 123;
    }
    static void cancel(long handle) {
        if (handle != 123 || closes != 0) throw new AssertionError("invalid cancel");
        cancels++;
    }
    static void close(long handle) {
        if (handle != 123) throw new AssertionError("invalid close");
        closes++;
        if ("late".equals(mode)) job.stop();
    }
    static int generate(long handle, String prompt, int w, int h, int steps, long seed, String file, String ref, Progress cb) {
        reference = ref;
        if (handle != 123 || w != 512 || h != 512 || steps != 4 || seed != 17 || !"a cat".equals(prompt)
                || mode.equals("opening")) throw new AssertionError("bad generate");
        cb.step(1, 4);
        cb.step(7, 4);
        if ("during".equals(mode)) { job.stop(); job.stop(); }
        cb.step(4, 4);
        try {
            if ("interrupted".equals(mode)) {
                Files.write(new File(file + ".tmp").toPath(), new byte[]{1, 2});
                return -3;
            }
            Files.write(new File(file).toPath(), new byte["invalid".equals(mode) ? 1 : 3]);
        } catch (IOException e) {
            throw new AssertionError(e);
        }
        if ("throw".equals(mode)) throw new IllegalStateException();
        return "fail".equals(mode) ? -3 : 0;
    }
}
