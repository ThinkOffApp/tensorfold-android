package com.thinkoff.tensorfold;

import java.io.File;

/** One worker owns open, generate and close. Stop may arrive from another thread, including during open. */
final class ImageJob {
    interface Check { boolean valid(File png); }
    private volatile boolean stopped;
    private long handle;

    synchronized void stop() {
        if (stopped) return;
        stopped = true;
        if (handle != 0) ImageNative.cancel(handle);
    }

    boolean draw(String dir, String kind, String description, int size, int steps, long seed, File output,
                 ImageNative.Progress progress, Check check) {
        return draw(dir, kind, description, size, steps, seed, output, null, progress, check);
    }

    /** {@code ref}: a finished picture whose characters come back in this one, or null. */
    boolean draw(String dir, String kind, String description, int size, int steps, long seed, File output, File ref,
                 ImageNative.Progress progress, Check check) {
        if (stopped || output.exists() || ref != null && !ref.isFile()) return false;
        File tmp = ImageFiles.partial(output);
        try {
            long h = ImageNative.open(dir, kind);
            if (h == 0) return false;
            int code;
            try {
                synchronized (this) {
                    if (stopped) return false;
                    handle = h;
                }
                code = ImageNative.generate(h, description, size, size, steps, seed, tmp.getAbsolutePath(),
                        ref == null ? null : ref.getAbsolutePath(),
                        (done, total) -> {
                            if (!stopped && done >= 0 && done <= total && total > 0) progress.step(done, total);
                        });
            } finally {
                // cancel must have returned before the handle can be freed.
                synchronized (this) { handle = 0; }
                ImageNative.close(h);
            }
            return code == 0 && !stopped && check.valid(tmp) && !stopped && tmp.renameTo(output);
        } finally {
            ImageFiles.clearPartial(output);
        }
    }
}
