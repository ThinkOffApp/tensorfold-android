package com.thinkoff.tensorfold;

import java.io.File;
import java.io.IOException;

/**
 * Whether a finished clip is a sound at all. A graphics chip can give a file that is one constant level at full strength
 * and still report success. The limits go by the clip's own level, so they hold before and after AudioLoop turns it down.
 */
final class StorySound {
    private static final double SILENT = 0.0005, PART_OF_PEAK = 0.0002, MOST_AT_PEAK = 0.02;
    /** A pause between two drops is constant too, but quiet. */
    private static final float QUIET = 0.01f;

    private StorySound() {}

    static boolean good(File wav) {
        AudioLoop.WavData data;
        try {
            data = AudioLoop.readWav(wav);
        } catch (IOException e) {
            return false;
        }
        float[] s = data.samples;
        if (s.length == 0) return false;
        double sum = 0, squares = 0;
        for (float v : s) {
            sum += v;
            squares += (double) v * v;
        }
        double mean = sum / s.length;
        if (Math.sqrt(Math.max(0, squares / s.length - mean * mean)) < SILENT) return false;   // silent, or one level
        float peak = AudioLoop.peak(s);
        int same = 0, top = 0;
        for (int i = 0; i < s.length; i++) {
            float level = Math.abs(s[i]);
            if (i >= data.channels && s[i] == s[i - data.channels] && level > QUIET) same++;
            if (peak - level <= peak * PART_OF_PEAK) top++;
        }
        return same <= s.length / 2 && top <= s.length * MOST_AT_PEAK;
    }
}
