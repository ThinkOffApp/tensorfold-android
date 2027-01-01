package com.thinkoff.tensorfold;

import java.io.File;
import java.nio.file.Files;

/** Host checks for seamless WAV looping, equal-power continuity, soft bedtime leveling and atomic I/O. */
public final class AudioLoopTest {
    private static int checks = 0;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    public static void main(String[] args) throws Exception {
        int sr = 44100;
        int ch = 2;
        int frames = 10 * sr; // 10.0 s stereo clip

        // 1. Construct a non-looping 10 s signal: ramps from -0.8 (head) to +0.8 (tail) + sine wave,
        //    so a naive raw loop has a massive 1.6-amplitude click at the wrap boundary!
        float[] raw = new float[frames * ch];
        for (int i = 0; i < frames; i++) {
            float ramp = -0.8f + 1.6f * ((float) i / (float) (frames - 1));
            float toneL = 0.15f * (float) Math.sin(2.0 * Math.PI * 220.0 * i / sr);
            float toneR = 0.15f * (float) Math.cos(2.0 * Math.PI * 330.0 * i / sr);
            raw[i * ch] = Math.max(-1f, Math.min(1f, ramp + toneL));
            raw[i * ch + 1] = Math.max(-1f, Math.min(1f, ramp + toneR));
        }

        File dir = Files.createTempDirectory("audio-loop-test").toFile();
        File inFile = new File(dir, "raw.wav");
        File loopFile = new File(dir, "loop.wav");
        File bedtimeFile = new File(dir, "bedtime.wav");
        try {
            AudioLoop.writeWavAtomic(inFile, new AudioLoop.WavData(sr, ch, raw));
            check(inFile.isFile() && inFile.length() == 44L + (long) frames * ch * 2L, "raw WAV size");
            check(!new File(inFile.getPath() + ".tmp").exists(), "no stray .tmp");

            // Read back and verify fidelity.
            AudioLoop.WavData readBack = AudioLoop.readWav(inFile);
            check(readBack.sampleRate == sr && readBack.channels == ch && readBack.frames == frames, "roundtrip metadata");
            float rawJump = Math.abs(readBack.samples[0] - readBack.samples[(frames - 1) * ch]);
            check(rawJump > 1.3f, "raw signal has large wrap discontinuity (" + rawJump + ")");

            // 2. Seamless 1.0 s crossfade loop -> 9.0 s output, ZERO click at wrap boundary.
            float dur = AudioLoop.makeSeamlessLoop(inFile, loopFile, 1.0f);
            check(Math.abs(dur - 9.0f) < 0.001f, "9.0s duration");
            AudioLoop.WavData looped = AudioLoop.readWav(loopFile);
            check(looped.frames == 9 * sr && looped.channels == ch && looped.sampleRate == sr, "looped metadata");

            float seamJumpL = Math.abs(looped.samples[0] - looped.samples[(looped.frames - 1) * ch]);
            float seamJumpR = Math.abs(looped.samples[1] - looped.samples[(looped.frames - 1) * ch + 1]);
            check(seamJumpL < 0.02f, "left wrap boundary click-free: " + seamJumpL);
            check(seamJumpR < 0.02f, "right wrap boundary click-free: " + seamJumpR);

            // Check no internal clicks anywhere across the crossfade-to-body join (i = fade - 1 -> fade).
            int fade = sr;
            float joinJumpL = Math.abs(looped.samples[fade * ch] - looped.samples[(fade - 1) * ch]);
            float joinJumpR = Math.abs(looped.samples[fade * ch + 1] - looped.samples[(fade - 1) * ch + 1]);
            check(joinJumpL < 0.02f && joinJumpR < 0.02f, "crossfade end join click-free: " + joinJumpL + "/" + joinJumpR);

            // 3. Bedtime loop: soft RMS (~0.08) and bounded peak (<= 0.35), still click-free.
            float bedDur = AudioLoop.makeBedtimeLoop(inFile, bedtimeFile);
            check(Math.abs(bedDur - 9.0f) < 0.001f, "bedtime 9.0s duration");
            AudioLoop.WavData bed = AudioLoop.readWav(bedtimeFile);
            float bedRms = AudioLoop.rms(bed.samples);
            float bedPeak = AudioLoop.peak(bed.samples);
            check(bedRms > 0.05f && bedRms <= AudioLoop.BEDTIME_TARGET_RMS + 0.01f, "bedtime RMS=" + bedRms);
            check(bedPeak <= AudioLoop.BEDTIME_PEAK_CAP + 0.005f, "bedtime peak=" + bedPeak);
            float bedSeam = Math.abs(bed.samples[0] - bed.samples[(bed.frames - 1) * ch]);
            check(bedSeam < 0.01f, "bedtime seam click-free: " + bedSeam);

            // 4. Soft fade-in / fade-out helper.
            AudioLoop.applySoftFade(bed, 0.5f, 0.5f);
            check(Math.abs(bed.samples[0]) < 0.001f && Math.abs(bed.samples[(bed.frames - 1) * ch]) < 0.001f, "fade edges near zero");

            // 5. Constant-amplitude sine check: equal-power crossfade preserves RMS (no volume dip).
            float[] sine = new float[4 * sr];
            for (int i = 0; i < sine.length; i++) sine[i] = 0.5f * (float) Math.sin(2.0 * Math.PI * 100.0 * i / sr);
            AudioLoop.WavData sineLoop = AudioLoop.overlapLoop(new AudioLoop.WavData(sr, 1, sine), 1.0f);
            float inRms = AudioLoop.rms(sine);
            float outRms = AudioLoop.rms(sineLoop.samples);
            check(Math.abs(outRms - inRms) < 0.05f, "equal-power preserves energy: " + inRms + " vs " + outRms);

            // 6. Spiky rain-like signal (low RMS 0.05 + single 0.96 transient) keeps audible ~0.08 RMS and peak <= 0.55.
            float[] spiky = new float[2 * sr];
            for (int i = 0; i < spiky.length; i++) {
                spiky[i] = 0.07f * (float) Math.sin(2.0 * Math.PI * 300.0 * i / sr);
            }
            spiky[1000] = 0.96f;
            spiky[1001] = -0.96f;
            AudioLoop.levelSoftly(spiky, AudioLoop.BEDTIME_TARGET_RMS, AudioLoop.BEDTIME_PEAK_CAP);
            float spikyRms = AudioLoop.rms(spiky);
            float spikyPeak = AudioLoop.peak(spiky);
            check(spikyRms >= 0.07f && spikyRms <= 0.09f, "spiky rain preserves audible bedtime RMS: " + spikyRms);
            check(spikyPeak <= AudioLoop.BEDTIME_PEAK_CAP + 0.002f, "spiky rain peak soft-limited: " + spikyPeak);

            // 7. Very short clip safely caps crossfade to frames / 3.
            AudioLoop.WavData tiny = AudioLoop.overlapLoop(new AudioLoop.WavData(sr, 1, new float[] {0.1f, 0.2f, 0.3f, 0.4f, 0.5f, 0.6f}), 5.0f);
            check(tiny.frames == 4, "short clip capped fade");
        } finally {
            for (File f : new File[] {inFile, loopFile, bedtimeFile, dir}) f.delete();
        }
        System.out.println("AudioLoopTest: " + checks + " checks passed");
    }
}
