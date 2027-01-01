package com.thinkoff.tensorfold;

import java.io.File;
import java.io.IOException;

/** Debug-only fixture. A soft tone that comes and goes, for sounds and for music. */
final class AudioNative {
    static final int OK = 0, CANCELLED = 10, ERR_WRITE_WAV = -3;
    interface Progress { void step(int done, int total); }
    private static volatile boolean stopped;

    static long open(String dir, String kind, String backend) {
        stopped = false;
        return 1;
    }

    static void cancel(long handle) { stopped = true; }
    static void close(long handle) {}

    static int generate(long handle, String prompt, float seconds, long seed, String file, Progress cb) {
        for (int i = 1; i <= 8; i++) {
            android.os.SystemClock.sleep(700);
            if (stopped) return CANCELLED;
            cb.step(i, 8);
        }
        int rate = 44_100;
        float[] both = new float[Math.round(seconds * rate) * 2];
        double pitch = 2 * Math.PI * (220 + seed % 220) / rate;
        for (int i = 0; i < both.length; i++) {
            int at = i / 2;
            both[i] = (float) (.3 * Math.sin(at * pitch) * (.6 + .4 * Math.sin(2 * Math.PI * at / rate)));
        }
        try {
            AudioLoop.writeWavAtomic(new File(file), new AudioLoop.WavData(rate, 2, both));
            return OK;
        } catch (IOException e) {
            return ERR_WRITE_WAV;
        }
    }
}
