package com.thinkoff.tensorfold;

import java.io.File;
import java.nio.file.Files;
import java.util.Random;

/** Which clips are a sound: also after AudioLoop has turned them into a quiet loop. */
public final class StorySoundTest {
    private static final int RATE = 8000;
    private static int n;

    interface Wave { double at(int i, Random random); }

    /** Four seconds in stereo, the right side a little quieter. */
    static void write(File file, Wave wave) throws java.io.IOException {
        Random random = new Random(1);
        float[] s = new float[RATE * 4 * 2];
        for (int i = 0; i < s.length; i += 2) {
            s[i] = (float) Math.max(-1, Math.min(1, wave.at(i / 2, random)));
            s[i + 1] = s[i] * 0.9f;
        }
        AudioLoop.writeWavAtomic(file, new AudioLoop.WavData(RATE, 2, s));
    }

    static void noise(File file) throws java.io.IOException { write(file, (i, r) -> 0.2 * r.nextGaussian() / 2); }

    private static void check(boolean good, String what, Wave wave) throws Exception {
        File dir = Files.createTempDirectory("story-sound").toFile(), raw = new File(dir, "raw.wav"), loop = new File(dir, "loop.wav");
        write(raw, wave);
        AudioLoop.makeBedtimeLoop(raw, loop);
        for (File f : new File[]{raw, loop}) {
            if (StorySound.good(f) != good) throw new AssertionError(what + ", " + f.getName());
            n++;
        }
    }

    public static void main(String[] args) throws Exception {
        check(true, "noise", (i, r) -> 0.2 * r.nextGaussian());
        check(true, "quiet noise", (i, r) -> 0.004 * r.nextGaussian());
        check(true, "steady tone", (i, r) -> 0.9 * Math.sin(i * 0.173));
        check(true, "drops with silence between", (i, r) -> i % RATE < RATE / 8 ? 0.5 * Math.sin(i * 0.4) * (1 - i % RATE / (RATE / 8.0)) : 0);
        check(false, "silence", (i, r) -> 0);
        check(false, "constant level at full strength", (i, r) -> -0.96);
        check(false, "a click, then a constant level", (i, r) -> i < RATE / 25 ? 0.8 * Math.sin(i * 0.2) : -0.96);
        check(false, "clipped", (i, r) -> 4 * Math.sin(i * 0.173));
        check(false, "switching between two levels", (i, r) -> i / 40 % 2 == 0 ? 0.9 : -0.9);
        File dir = Files.createTempDirectory("story-sound").toFile(), text = new File(dir, "text.wav");
        Files.write(text.toPath(), new byte[200]);
        if (StorySound.good(text) || StorySound.good(new File(dir, "missing.wav"))) throw new AssertionError("no WAV");
        System.out.println("StorySoundTest: " + (n + 2) + " checks passed");
    }
}
