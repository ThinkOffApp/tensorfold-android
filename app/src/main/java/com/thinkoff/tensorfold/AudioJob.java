package com.thinkoff.tensorfold;

import java.io.File;
import java.io.IOException;

/**
 * One audio worker owns open, generate, optional seamless-loop post-processing, WAV validation and close.
 * {@link #stop()} may arrive from another thread at any moment, including while {@code open()} is running.
 * Mirrors {@code ImageJob} and decouples from JNI via {@link Engine} so the host JVM tests every path directly.
 */
final class AudioJob {
    enum LoopMode { NONE, SEAMLESS, BEDTIME }

    interface Progress {
        void step(int done, int total);
    }

    /** Thin bridge to {@code AudioNative} (or a host test double). */
    interface Engine {
        long open(String modelDir, String variant, String backend);
        int generate(long handle, String prompt, float seconds, long seed, String outWav, Progress progress);
        void cancel(long handle);
        void close(long handle);
    }

    private final Engine engine;
    private volatile boolean stopped;
    private long handle;

    AudioJob(Engine engine) {
        this.engine = engine;
    }

    synchronized void stop() {
        if (stopped) return;
        stopped = true;
        if (handle != 0L) engine.cancel(handle);
    }

    boolean render(String modelDir, String variant, String backend, String description,
                   float seconds, long seed, LoopMode loopMode, File output, Progress progress) {
        if (engine == null || stopped || output == null || output.exists()
                || modelDir == null || variant == null || description == null || description.isEmpty()
                || !(seconds > 0f)) {
            return false;
        }
        File parent = output.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) return false;
        File rawTmp = AudioFiles.partial(output);
        try {
            long h = engine.open(modelDir, variant, backend == null ? "auto" : backend);
            if (h == 0L) return false;
            int code;
            try {
                synchronized (this) {
                    if (stopped) return false;
                    handle = h;
                }
                code = engine.generate(h, description, seconds, seed, rawTmp.getAbsolutePath(),
                        (done, total) -> {
                            if (!stopped && progress != null && done >= 0 && done <= total && total > 0) {
                                progress.step(done, total);
                            }
                        });
            } finally {
                // cancel() must have returned before the native handle can be freed.
                synchronized (this) { handle = 0L; }
                engine.close(h);
            }
            if (code != 0 || stopped || !validWav(rawTmp)) return false;

            File readyFile = rawTmp;
            LoopMode mode = loopMode == null ? LoopMode.NONE : loopMode;
            if (mode != LoopMode.NONE) {
                File loopTmp = AudioFiles.loopPartial(output);
                try {
                    if (mode == LoopMode.BEDTIME) {
                        AudioLoop.makeBedtimeLoop(rawTmp, loopTmp);
                    } else {
                        AudioLoop.makeSeamlessLoop(rawTmp, loopTmp, AudioLoop.DEFAULT_CROSSFADE_SECONDS);
                    }
                } catch (IOException e) {
                    return false;
                }
                if (stopped || !validWav(loopTmp)) return false;
                readyFile = loopTmp;
            }
            return !stopped && readyFile.renameTo(output);
        } finally {
            AudioFiles.clearPartial(output);
        }
    }

    static final float MIN_PEAK = 0.01f;
    static final float MIN_AC_RMS = 0.003f;
    static final float MAX_ABS_MEAN = 0.20f;
    static final float FLAT_STEP_EPS = 0.0005f;
    static final float MAX_FLAT_STEP_FRACTION = 0.90f;
    static final float CLIP_ABS_THRESHOLD = 0.95f;
    static final float MAX_CLIP_ABS_FRACTION = 0.10f;
    static final float NEAR_PEAK_MIN = 0.30f;
    static final float MAX_NEAR_PEAK_FRACTION = 0.20f;

    /** Returns null when the WAV file has a valid header and healthy AC audio signal, or a short rejection reason. */
    static String checkWav(File wav) {
        if (wav == null || !wav.isFile() || wav.length() <= 44L) return "missing or empty WAV";
        try {
            return checkSignal(AudioLoop.readWav(wav));
        } catch (IOException e) {
            return "unreadable WAV";
        }
    }

    /**
     * Rejects broken audio renders (such as saturated GPU output pinned near a rail, constant DC, heavy clipping,
     * or silence). Returns null when the signal looks like valid audio, or a short reason string otherwise.
     */
    static String checkSignal(AudioLoop.WavData data) {
        if (data == null || data.frames <= 0 || data.sampleRate <= 0 || data.channels <= 0) {
            return "empty audio";
        }
        float[] s = data.samples;
        int n = data.frames * data.channels;
        if (n <= 0 || s.length < n) return "empty audio";

        double sum = 0.0;
        float peak = 0f;
        int clipAbs = 0;
        for (int i = 0; i < n; i++) {
            float v = s[i];
            if (!Float.isFinite(v)) return "non-finite sample";
            sum += v;
            float a = Math.abs(v);
            if (a > peak) peak = a;
            if (a >= CLIP_ABS_THRESHOLD) clipAbs++;
        }
        double mean = sum / (double) n;

        double varSum = 0.0;
        int nearPeak = 0;
        float nearPeakCut = peak * 0.98f;
        for (int i = 0; i < n; i++) {
            double d = s[i] - mean;
            varSum += d * d;
            if (peak >= NEAR_PEAK_MIN && Math.abs(s[i]) >= nearPeakCut) nearPeak++;
        }
        double acRms = Math.sqrt(varSum / (double) n);

        // Per-channel consecutive-sample flatness catches click-then-flat / DC-pinned outputs even with an initial pop.
        int ch = data.channels;
        int totalSteps = (data.frames - 1) * ch;
        int flatSteps = 0;
        for (int i = ch; i < n; i++) {
            if (Math.abs(s[i] - s[i - ch]) <= FLAT_STEP_EPS) flatSteps++;
        }
        double flatFrac = totalSteps > 0 ? (double) flatSteps / (double) totalSteps : 1.0;
        double clipAbsFrac = (double) clipAbs / (double) n;
        double nearPeakFrac = (double) nearPeak / (double) n;

        if (peak < MIN_PEAK) return "silence";
        if (Math.abs(mean) > MAX_ABS_MEAN || flatFrac > MAX_FLAT_STEP_FRACTION) return "constant";
        if (acRms < MIN_AC_RMS) return "silence";
        if (clipAbsFrac > MAX_CLIP_ABS_FRACTION || (peak >= NEAR_PEAK_MIN && nearPeakFrac > MAX_NEAR_PEAK_FRACTION)) {
            return "clipping";
        }
        return null;
    }

    static boolean validWav(File wav) {
        return checkWav(wav) == null;
    }
}
