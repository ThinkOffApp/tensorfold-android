package com.thinkoff.tensorfold;

import java.util.List;

/**
 * One recording: whether it can be the text at all, and what is done to it before it goes into the book. The limits come
 * from 66 takes of picture book pages by the same voice, tone and steps on a Mac (31 Dec 2026). One was broken: it did not
 * end by itself, 22.7 s for three words. The other 65 took 0.24 to 0.54 s a word from 30 words on and up to 4.3 s for a
 * title of four, paused for 1.9 s at most, and none had a sample over 0.9. Their speech without its pauses took 0.051 to
 * 0.126 s a letter, which tells a page that ends early better than its whole length does: of 64 good pages cut to their first
 * half, 55 are refused, of those cut to 70%, 13. A missing word or sentence can't be noticed here.
 */
final class VoiceTake {
    /** Under this a moment is a pause. The quietest speech of the 65 was at 0.05 over a whole page. */
    private static final float QUIET = 0.006f, SILENT = 0.02f, FULL = 0.985f;
    private static final double LEAST = 0.045, MOST = 0.6, EXTRA = 2.5, PAUSE = 2.5, CLIPPED = 0.0005;
    /** The loudness of the spoken parts, the same on every page, and the highest peak. Raw takes differ by a factor of two. */
    private static final float LEVEL = 0.14f, PEAK = 0.89f, GAIN = 4f;
    private static final double BEFORE = 0.06, AFTER = 0.2, BETWEEN = 0.35;

    private VoiceTake() {}

    /** 160 ms of silence. Shorter ones belong to the words. */
    private static final int GAP = 8;

    static int words(String text) { return text.trim().isEmpty() ? 0 : text.trim().split("\\s+").length; }

    /** The level of each 20 ms. */
    private static float[] levels(AudioLoop.WavData take) {
        int window = Math.max(1, take.sampleRate / 50);
        float[] levels = new float[take.frames / window];
        for (int i = 0; i < levels.length; i++) {
            double sum = 0;
            for (int j = i * window; j < (i + 1) * window; j++) sum += (double) take.samples[j] * take.samples[j];
            levels[i] = (float) Math.sqrt(sum / window);
        }
        return levels;
    }

    /** The first and the last moment that is no silence, or null. */
    private static int[] spoken(float[] levels) {
        int first = 0, last = levels.length - 1;
        while (first <= last && levels[first] <= QUIET) first++;
        while (last > first && levels[last] <= QUIET) last--;
        return first > last ? null : new int[]{first, last};
    }

    /** Null when it is good, or what is wrong with it, in words without anything of the story. */
    static String fault(AudioLoop.WavData take, String text) {
        int words = words(text), letters = (int) text.codePoints().filter(Character::isLetter).count();
        if (take.channels != 1) return "not mono";
        String broken = AudioJob.checkSignal(take);
        if (broken != null) return broken;
        float[] levels = levels(take);
        int[] on = spoken(levels);
        if (on == null) return "silence";
        double squares = 0, seconds = (on[1] - on[0] + 1) / 50.0;
        int gap = 0, longest = 0, pauses = 0;
        for (int i = on[0]; i <= on[1]; i++) {
            squares += (double) levels[i] * levels[i];
            if (levels[i] <= QUIET) gap++;
            else {
                if (gap >= GAP) pauses += gap;
                gap = 0;
            }
            longest = Math.max(longest, gap);
        }
        if (Math.sqrt(squares / (on[1] - on[0] + 1)) < SILENT) return "too quiet";
        String length = String.format(java.util.Locale.US, " (%.1f s for %d words)", seconds, words);
        if (seconds - pauses / 50.0 < LEAST * letters) return "too short" + length;
        if (seconds > EXTRA + MOST * words) return "too long" + length;
        if (longest / 50.0 > PAUSE) return "a pause of " + longest / 50.0 + " s";
        int full = 0;
        for (float v : take.samples) if (Math.abs(v) >= FULL) full++;
        return full > CLIPPED * take.samples.length ? "clipping" : null;
    }

    private static final double BURST = 0.6, BURST_PAUSE = 0.5;

    /**
     * Where the text ends. After it some takes have a pause and then a breath or a stray syllable. A last sound is that,
     * and no word of the text, when it is far too short for the last sentence. In 76 takes this lost no word.
     */
    private static int end(float[] levels, int[] on, String text) {
        int last = on[1], start = last;
        for (int i = last, quiet = 0; i > on[0] && quiet < GAP; i--) {
            if (levels[i] > QUIET) {
                start = i;
                quiet = 0;
            } else quiet++;
        }
        int before = start - 1;
        while (before > on[0] && levels[before] <= QUIET) before--;
        String[] sentences = text.split("[,.!?:;]+[\"”’]?\\s*");
        long letters = sentences.length == 0 ? 0
                : sentences[sentences.length - 1].codePoints().filter(Character::isLetter).count();
        boolean burst = (start - before) / 50.0 >= BURST_PAUSE
                && (last - start + 1) / 50.0 < Math.min(BURST, LEAST * letters);
        return burst ? before : last;
    }

    /** Without the silence around it, at the level of all pages. Only for a take without a fault. */
    static float[] polish(AudioLoop.WavData take, String text) {
        float[] levels = levels(take);
        int[] on = spoken(levels);
        on[1] = end(levels, on, text);
        int window = take.sampleRate / 50, rate = take.sampleRate;
        int from = Math.max(0, on[0] * window - (int) (BEFORE * rate));
        int to = Math.min(take.frames, (on[1] + 1) * window + (int) (AFTER * rate));
        float top = 0;
        for (float l : levels) top = Math.max(top, l);
        double squares = 0;
        int n = 0;
        for (float l : levels) {
            if (l <= top / 4) continue;
            squares += (double) l * l;
            n++;
        }
        float gain = Math.min(GAIN, Math.min(LEVEL / (float) Math.sqrt(squares / n), PEAK / AudioLoop.peak(take.samples)));
        float[] out = new float[to - from];
        int in = Math.min(out.length, rate / 100), end = Math.min(out.length, rate / 20);
        for (int i = 0; i < out.length; i++) {
            float fade = Math.min(1f, Math.min((i + 1f) / in, (out.length - i) / (float) end));
            out[i] = take.samples[from + i] * gain * fade;
        }
        return out;
    }

    /** The parts of a page, with the pause of a new sentence between them. */
    static AudioLoop.WavData join(List<float[]> parts, int rate) {
        int pause = (int) (BETWEEN * rate), length = pause * (parts.size() - 1), at = 0;
        for (float[] part : parts) length += part.length;
        float[] all = new float[length];
        for (float[] part : parts) {
            System.arraycopy(part, 0, all, at, part.length);
            at += part.length + pause;
        }
        return new AudioLoop.WavData(rate, 1, all);
    }
}
