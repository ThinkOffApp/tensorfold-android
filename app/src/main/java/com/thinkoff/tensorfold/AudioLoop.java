package com.thinkoff.tensorfold;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Pure-Java 16-bit PCM WAV post-processing for Dreamworld background loops:
 *  - Equal-power (sine/cosine) overlap-add crossfade turns a generated 10 s sa3.cpp clip into a click-free seamless
 *    loop (~9 s) with zero waveform discontinuity and constant perceived energy across the wrap boundary.
 *  - Optional gentle RMS leveling and peak ceiling keeps ambient rain, campfire, or piano softly underneath TTS
 *    narration (bedtime Rule 7) instead of playing at full 0.964 normalized peak.
 *
 * Writes atomically via {@code .tmp} + rename. No Android dependencies; tested on the host JVM.
 */
final class AudioLoop {
    static final float DEFAULT_CROSSFADE_SECONDS = 1.0f;
    /** Gentle ambience target (-22 dBFS RMS, soft-knee ceiling 0.55) so BookAudio's 0.24 mix stays clearly audible. */
    static final float BEDTIME_TARGET_RMS = 0.08f;
    static final float BEDTIME_PEAK_CAP = 0.55f;
    private static final float MAX_BOOST = 2.0f;

    private AudioLoop() {}

    static final class WavData {
        final int sampleRate;
        final int channels;
        final int frames;
        /** Interleaved float samples in [-1, 1], length = frames * channels. */
        final float[] samples;

        WavData(int sampleRate, int channels, float[] samples) {
            this.sampleRate = sampleRate;
            this.channels = channels;
            this.frames = channels > 0 ? samples.length / channels : 0;
            this.samples = samples;
        }
    }

    /**
     * Converts {@code inWav} into a click-free seamless loop at {@code outWav}, without changing volume.
     * Returns the output duration in seconds.
     */
    static float makeSeamlessLoop(File inWav, File outWav, float crossfadeSeconds) throws IOException {
        return makeSeamlessLoop(inWav, outWav, crossfadeSeconds, 0f, 0f);
    }

    /**
     * Converts {@code inWav} into a soft, click-free bedtime loop suitable for playing underneath TTS narration.
     * Returns the output duration in seconds.
     */
    static float makeBedtimeLoop(File inWav, File outWav) throws IOException {
        return makeSeamlessLoop(inWav, outWav, DEFAULT_CROSSFADE_SECONDS, BEDTIME_TARGET_RMS, BEDTIME_PEAK_CAP);
    }

    /**
     * Equal-power overlap-add seamless loop + optional soft RMS leveling and peak cap.
     * {@code targetRms <= 0} disables RMS leveling; {@code peakCap <= 0} disables peak capping.
     */
    static float makeSeamlessLoop(File inWav, File outWav, float crossfadeSeconds,
                                  float targetRms, float peakCap) throws IOException {
        WavData in = readWav(inWav);
        WavData looped = overlapLoop(in, crossfadeSeconds);
        if (targetRms > 0f || peakCap > 0f) {
            levelSoftly(looped.samples, targetRms, peakCap);
        }
        writeWavAtomic(outWav, looped);
        return (float) looped.frames / (float) looped.sampleRate;
    }

    /**
     * Equal-power overlap-add: blends the tail {@code [M .. N-1]} into the head {@code [0 .. F-1]} so that
     * {@code out[M-1] == in[M-1]} transitions directly into {@code out[0] ≈ in[M]} when looped.
     */
    static WavData overlapLoop(WavData in, float crossfadeSeconds) {
        if (in.frames <= 0 || in.channels <= 0) {
            return new WavData(in.sampleRate, in.channels, new float[0]);
        }
        int fade = Math.round(Math.max(0f, crossfadeSeconds) * in.sampleRate);
        int maxFade = in.frames / 3;
        if (fade > maxFade) fade = maxFade;
        if (fade <= 0) {
            return new WavData(in.sampleRate, in.channels, in.samples.clone());
        }
        int outFrames = in.frames - fade;
        int ch = in.channels;
        float[] out = new float[outFrames * ch];

        for (int i = 0; i < fade; i++) {
            double t = (i + 0.5) / (double) fade;
            double angle = 0.5 * Math.PI * t;
            float wHead = (float) Math.sin(angle);
            float wTail = (float) Math.cos(angle);
            int headBase = i * ch;
            int tailBase = (outFrames + i) * ch;
            for (int c = 0; c < ch; c++) {
                out[headBase + c] = clampSample(wHead * in.samples[headBase + c] + wTail * in.samples[tailBase + c]);
            }
        }
        int copyStart = fade * ch;
        int copyLen = (outFrames - fade) * ch;
        System.arraycopy(in.samples, copyStart, out, copyStart, copyLen);
        return new WavData(in.sampleRate, ch, out);
    }

    /** Applies an optional soft fade-in and/or fade-out (cosine ramp) in place, e.g. for non-looped clips. */
    static void applySoftFade(WavData wav, float fadeInSeconds, float fadeOutSeconds) {
        int ch = wav.channels;
        int n = wav.frames;
        if (n <= 0 || ch <= 0) return;
        int fin = Math.min(n, Math.max(0, Math.round(fadeInSeconds * wav.sampleRate)));
        int fout = Math.min(n, Math.max(0, Math.round(fadeOutSeconds * wav.sampleRate)));
        for (int i = 0; i < fin; i++) {
            float g = (float) (0.5 - 0.5 * Math.cos(Math.PI * (i + 0.5) / (double) fin));
            int base = i * ch;
            for (int c = 0; c < ch; c++) wav.samples[base + c] *= g;
        }
        for (int i = 0; i < fout; i++) {
            float g = (float) (0.5 - 0.5 * Math.cos(Math.PI * (i + 0.5) / (double) fout));
            int base = (n - 1 - i) * ch;
            for (int c = 0; c < ch; c++) wav.samples[base + c] *= g;
        }
    }

    /**
     * Scales samples to target RMS (capped at MAX_BOOST) and applies a smooth tanh soft-knee ceiling at
     * {@code peakCap} (linear up to {@code 0.80 * peakCap}), so rare transient spikes (like a single raindrop at 0.96)
     * never pull the entire ambient track down below audibility when BookAudio applies its 0.24 playback volume.
     */
    static void levelSoftly(float[] samples, float targetRms, float peakCap) {
        if (samples.length == 0) return;
        double sumSq = 0.0;
        float peak = 0f;
        for (float s : samples) {
            sumSq += (double) s * (double) s;
            float a = Math.abs(s);
            if (a > peak) peak = a;
        }
        if (peak <= 1e-6f) return;
        float rms = (float) Math.sqrt(sumSq / samples.length);
        float gain = 1.0f;
        if (targetRms > 0f && rms > 1e-6f) {
            gain = Math.min(MAX_BOOST, targetRms / rms);
        } else if (peakCap > 0f && peak > peakCap) {
            gain = peakCap / peak;
        }
        float knee = peakCap > 0f ? peakCap * 0.80f : 0f;
        float headroom = peakCap - knee;
        for (int i = 0; i < samples.length; i++) {
            float v = samples[i] * gain;
            if (peakCap > 0f) {
                float a = Math.abs(v);
                if (a > knee && headroom > 1e-6f) {
                    float limited = knee + headroom * (float) Math.tanh((a - knee) / headroom);
                    v = v < 0f ? -limited : limited;
                }
            }
            samples[i] = clampSample(v);
        }
    }

    /** Measures RMS amplitude across all samples. */
    static float rms(float[] samples) {
        if (samples.length == 0) return 0f;
        double sumSq = 0.0;
        for (float s : samples) sumSq += (double) s * (double) s;
        return (float) Math.sqrt(sumSq / samples.length);
    }

    /** Measures max absolute amplitude across all samples. */
    static float peak(float[] samples) {
        float p = 0f;
        for (float s : samples) {
            float a = Math.abs(s);
            if (a > p) p = a;
        }
        return p;
    }

    /** Reads a 16-bit signed LE PCM RIFF/WAVE file, walking arbitrary subchunks cleanly. */
    static WavData readWav(File file) throws IOException {
        if (file == null || !file.isFile()) throw new IOException("WAV file not found: " + file);
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(file), 65536))) {
            byte[] riff = new byte[12];
            in.readFully(riff);
            if (!tag(riff, 0, "RIFF") || !tag(riff, 8, "WAVE")) {
                throw new IOException("Not a RIFF/WAVE file: " + file.getName());
            }
            int audioFormat = -1, channels = 0, sampleRate = 0, bitsPerSample = 0;
            byte[] pcm = null;
            byte[] hdr = new byte[8];
            while (readExactOrEof(in, hdr)) {
                int chunkSize = le32(hdr, 4);
                if (chunkSize < 0) throw new IOException("Invalid WAV chunk size");
                if (tag(hdr, 0, "fmt ")) {
                    if (chunkSize < 16) throw new IOException("Truncated WAV fmt chunk");
                    byte[] fmt = new byte[chunkSize];
                    in.readFully(fmt);
                    audioFormat = le16(fmt, 0);
                    channels = le16(fmt, 2);
                    sampleRate = le32(fmt, 4);
                    bitsPerSample = le16(fmt, 14);
                } else if (tag(hdr, 0, "data")) {
                    pcm = new byte[chunkSize];
                    in.readFully(pcm);
                } else {
                    skipFully(in, chunkSize);
                }
                if ((chunkSize & 1) != 0) skipFully(in, 1); // RIFF word-alignment pad
            }
            if (audioFormat != 1 || bitsPerSample != 16 || channels < 1 || channels > 8 || sampleRate <= 0 || pcm == null) {
                throw new IOException("Unsupported WAV format (need 16-bit PCM): format=" + audioFormat
                        + " bits=" + bitsPerSample + " ch=" + channels + " sr=" + sampleRate);
            }
            int sampleCount = pcm.length / 2;
            int aligned = (sampleCount / channels) * channels;
            float[] samples = new float[aligned];
            for (int i = 0; i < aligned; i++) {
                short s = (short) ((pcm[2 * i] & 0xFF) | ((pcm[2 * i + 1] & 0xFF) << 8));
                samples[i] = s / 32768.0f;
            }
            return new WavData(sampleRate, channels, samples);
        }
    }

    /** Writes a canonical 16-bit signed LE PCM WAV file atomically via {@code .tmp} + rename. */
    static void writeWavAtomic(File outWav, WavData wav) throws IOException {
        if (outWav == null) throw new IOException("outWav is null");
        File parent = outWav.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("Could not create directory: " + parent);
        }
        int totalSamples = wav.frames * wav.channels;
        long dataBytes64 = (long) totalSamples * 2L;
        if (dataBytes64 > 0x7FFFFFFFL) throw new IOException("WAV payload exceeds 2 GB");
        int dataBytes = (int) dataBytes64;
        int riffBytes = 36 + dataBytes;

        File tmp = new File(outWav.getPath() + ".tmp");
        try (OutputStream out = new BufferedOutputStream(new FileOutputStream(tmp), 65536)) {
            byte[] hdr = new byte[44];
            putTag(hdr, 0, "RIFF");
            putLe32(hdr, 4, riffBytes);
            putTag(hdr, 8, "WAVE");
            putTag(hdr, 12, "fmt ");
            putLe32(hdr, 16, 16);
            putLe16(hdr, 20, 1); // PCM
            putLe16(hdr, 22, wav.channels);
            putLe32(hdr, 24, wav.sampleRate);
            putLe32(hdr, 28, wav.sampleRate * wav.channels * 2);
            putLe16(hdr, 32, wav.channels * 2);
            putLe16(hdr, 34, 16);
            putTag(hdr, 36, "data");
            putLe32(hdr, 40, dataBytes);
            out.write(hdr);

            byte[] buf = new byte[8192];
            int bi = 0;
            for (int i = 0; i < totalSamples; i++) {
                float s = clampSample(wav.samples[i]);
                int v = Math.round(s * 32767.0f);
                if (v < -32768) v = -32768;
                if (v > 32767) v = 32767;
                buf[bi++] = (byte) (v & 0xFF);
                buf[bi++] = (byte) ((v >> 8) & 0xFF);
                if (bi == buf.length) {
                    out.write(buf, 0, bi);
                    bi = 0;
                }
            }
            if (bi > 0) out.write(buf, 0, bi);
        } catch (IOException e) {
            tmp.delete();
            throw e;
        }
        if (!tmp.renameTo(outWav)) {
            tmp.delete();
            throw new IOException("Could not rename " + tmp.getName() + " to " + outWav.getName());
        }
    }

    private static float clampSample(float s) {
        if (!Float.isFinite(s)) return 0f;
        if (s > 1f) return 1f;
        if (s < -1f) return -1f;
        return s;
    }

    private static boolean readExactOrEof(InputStream in, byte[] dst) throws IOException {
        int off = 0;
        while (off < dst.length) {
            int r = in.read(dst, off, dst.length - off);
            if (r < 0) {
                if (off == 0) return false;
                throw new IOException("Unexpected EOF inside WAV chunk header");
            }
            off += r;
        }
        return true;
    }

    private static void skipFully(InputStream in, long n) throws IOException {
        long rem = n;
        while (rem > 0) {
            long skipped = in.skip(rem);
            if (skipped <= 0) {
                if (in.read() < 0) throw new IOException("Unexpected EOF skipping WAV chunk");
                rem--;
            } else {
                rem -= skipped;
            }
        }
    }

    private static boolean tag(byte[] b, int off, String s) {
        return b[off] == s.charAt(0) && b[off + 1] == s.charAt(1) && b[off + 2] == s.charAt(2) && b[off + 3] == s.charAt(3);
    }

    private static int le16(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8);
    }

    private static int le32(byte[] b, int off) {
        return (b[off] & 0xFF) | ((b[off + 1] & 0xFF) << 8)
                | ((b[off + 2] & 0xFF) << 16) | ((b[off + 3] & 0xFF) << 24);
    }

    private static void putTag(byte[] b, int off, String s) {
        for (int i = 0; i < 4; i++) b[off + i] = (byte) s.charAt(i);
    }

    private static void putLe16(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >> 8) & 0xFF);
    }

    private static void putLe32(byte[] b, int off, int v) {
        b[off] = (byte) (v & 0xFF);
        b[off + 1] = (byte) ((v >> 8) & 0xFF);
        b[off + 2] = (byte) ((v >> 16) & 0xFF);
        b[off + 3] = (byte) ((v >> 24) & 0xFF);
    }
}
