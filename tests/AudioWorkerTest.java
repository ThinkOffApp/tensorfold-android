package com.thinkoff.tensorfold;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/** Host tests for AudioRequest, AudioFiles, and AudioJob (normal, seamless loop, bedtime loop, cancel, corrupt WAV). */
public final class AudioWorkerTest {
    private static int checks = 0;

    private static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }

    private static void writeToneWav(File out, int seconds) throws IOException {
        int sr = 44100, ch = 2, frames = seconds * sr;
        float[] samples = new float[frames * ch];
        for (int i = 0; i < frames; i++) {
            float env = 0.15f + 0.35f * ((float) i / (float) (frames - 1));
            float l = env * (float) Math.sin(2.0 * Math.PI * 220.0 * i / sr);
            float r = env * (float) Math.cos(2.0 * Math.PI * 330.0 * i / sr);
            samples[i * ch] = l;
            samples[i * ch + 1] = r;
        }
        AudioLoop.writeWavAtomic(out, new AudioLoop.WavData(sr, ch, samples));
    }

    public static void main(String[] args) throws Exception {
        testRequest();
        testFiles();
        testSignalQuality();
        testJob();
        System.out.println("AudioWorkerTest: " + checks + " checks passed");
    }

    private static void testRequest() {
        AudioRequest r = AudioRequest.parse("make a 15 second sound of rain on a tent");
        check(r != null && r.refusal == null && "sfx".equals(r.kind) && r.seconds == 15
                && "rain on a tent".equals(r.description) && !r.needsTranslation(), "en sfx request");

        AudioRequest fi = AudioRequest.parse("tee rauhallista pianomusiikkia");
        check(fi != null && fi.refusal == null && "music".equals(fi.kind) && fi.needsTranslation(), "fi music needs translation");

        AudioRequest bad = AudioRequest.parse("make a sound of nazi march propaganda");
        check(bad != null && bad.refusal != null && bad.line == null && bad.description == null, "refused drops text");

        check(AudioRequest.parse("play music") == null, "non-audio returns null");
        check(AudioRequest.checkTranslation("gentle rain on a tent", true) == null, "valid bedtime translation");
        check(AudioRequest.checkTranslation("police siren screaming", true) != null, "bedtime blocks frightening translation");
        check(AudioRequest.checkTranslation("police siren passing", false) == null, "non-bedtime allows siren");
        check(AudioRequest.checkTranslation("line1\nline2", false) != null, "newline rejected in translation");
        check(AudioRequest.checkTranslation("", false) != null, "empty translation rejected");

        AudioRequest cue = AudioRequest.forStoryCue("soft owl hooting in pines", "small-sfx", 0, true);
        check(cue != null && cue.refusal == null && "sfx".equals(cue.kind) && cue.seconds == 10, "story cue defaults 10s");
        AudioRequest scaryCue = AudioRequest.forStoryCue("loud explosion and bangs", "sfx", 10, true);
        check(scaryCue != null && scaryCue.refusal != null && scaryCue.description == null, "bedtime story cue blocked");
        AudioRequest adultCue = AudioRequest.forStoryCue("loud explosion and bangs", "sfx", 10, false);
        check(adultCue != null && adultCue.refusal == null, "adult story cue allowed");
        check(AudioRequest.forStoryCue("rain", "voice", 10, true) == null, "unknown kind rejected");
    }

    private static void testFiles() throws Exception {
        File base = Files.createTempDirectory("audio-files-test").toFile();
        try {
            String n = AudioFiles.name();
            check(n.endsWith(".wav"), "uuid wav name");
            File f = AudioFiles.file(base, "12345", n);
            check(f != null && f.getPath().endsWith(File.separator + "sounds" + File.separator + "12345" + File.separator + n), "valid path");
            check(AudioFiles.file(base, "../etc", n) == null, "chat traversal blocked");
            check(AudioFiles.file(base, "12345", "../evil.wav") == null, "file traversal blocked");
            check(AudioFiles.file(base, "12345", "not-a-uuid.wav") == null, "non-uuid blocked");

            f.getParentFile().mkdirs();
            try (FileOutputStream o = new FileOutputStream(AudioFiles.partial(f))) { o.write(1); }
            try (FileOutputStream o = new FileOutputStream(new File(AudioFiles.partial(f).getPath() + ".tmp"))) { o.write(1); }
            try (FileOutputStream o = new FileOutputStream(AudioFiles.loopPartial(f))) { o.write(1); }
            AudioFiles.clearPartial(f);
            check(!AudioFiles.partial(f).exists() && !AudioFiles.loopPartial(f).exists()
                    && !new File(AudioFiles.partial(f).getPath() + ".tmp").exists(), "clearPartial removes all temps");

            writeToneWav(f, 3);
            check(AudioFiles.millis(f) == 3000 && AudioFiles.millis(new File(base, "none.wav")) == 0, "length of a clip");
            AudioFiles.delete(base, "12345");
            check(!f.exists() && !f.getParentFile().exists(), "delete removes chat sounds dir");
        } finally {
            new File(base, "sounds").delete();
            base.delete();
        }
    }

    private static void testSignalQuality() throws Exception {
        int sr = 44100, ch = 2, frames = 2 * sr;
        File base = Files.createTempDirectory("audio-sig-test").toFile();
        try {
            // 1. Silence: all zeros and ultra-quiet hum.
            File silent = new File(base, "silent.wav");
            AudioLoop.writeWavAtomic(silent, new AudioLoop.WavData(sr, ch, new float[frames * ch]));
            check("silence".equals(AudioJob.checkWav(silent)) && !AudioJob.validWav(silent), "all-zero silence rejected");

            float[] quiet = new float[frames * ch];
            for (int i = 0; i < frames; i++) {
                float v = 0.002f * (float) Math.sin(2.0 * Math.PI * 220.0 * i / sr);
                quiet[i * ch] = v;
                quiet[i * ch + 1] = v;
            }
            File tooQuiet = new File(base, "too_quiet.wav");
            AudioLoop.writeWavAtomic(tooQuiet, new AudioLoop.WavData(sr, ch, quiet));
            check("silence".equals(AudioJob.checkWav(tooQuiet)) && !AudioJob.validWav(tooQuiet), "sub-floor silence rejected");

            // 2. Constant level: flat DC +0.4, click-then-flat at 0.2, and exact RedMagic GPU bug (1% click + 99% at -31500/32768).
            float[] flatDc = new float[frames * ch];
            java.util.Arrays.fill(flatDc, 0.4f);
            File dcFile = new File(base, "flat_dc.wav");
            AudioLoop.writeWavAtomic(dcFile, new AudioLoop.WavData(sr, ch, flatDc));
            check("constant".equals(AudioJob.checkWav(dcFile)) && !AudioJob.validWav(dcFile), "flat DC rejected");

            float[] clickFlat = new float[frames * ch];
            for (int i = 0; i < frames; i++) {
                float v = i < frames / 100 ? (float) Math.sin(2.0 * Math.PI * 440.0 * i / sr) * 0.5f : 0.15f;
                clickFlat[i * ch] = v;
                clickFlat[i * ch + 1] = v;
            }
            File clickFlatFile = new File(base, "click_flat.wav");
            AudioLoop.writeWavAtomic(clickFlatFile, new AudioLoop.WavData(sr, ch, clickFlat));
            check("constant".equals(AudioJob.checkWav(clickFlatFile)) && !AudioJob.validWav(clickFlatFile), "click-then-flat rejected");

            float[] gpuPinned = new float[frames * ch];
            float rail = -31500.0f / 32768.0f;
            for (int i = 0; i < frames; i++) {
                float v = i < frames / 100 ? (float) Math.sin(2.0 * Math.PI * 100.0 * i / sr) * 0.8f : rail;
                gpuPinned[i * ch] = v;
                gpuPinned[i * ch + 1] = v;
            }
            File gpuFile = new File(base, "gpu_pinned.wav");
            AudioLoop.writeWavAtomic(gpuFile, new AudioLoop.WavData(sr, ch, gpuPinned));
            check(AudioJob.checkWav(gpuFile) != null && !AudioJob.validWav(gpuFile), "RedMagic GPU pinned rail rejected");

            // 3. Clipping: full-scale clipped sine (+-1.0), sa3-normalized clipped wave (+-0.9635), and attenuated clipped wave (+-0.5).
            float[] clipFull = new float[frames * ch];
            float[] clipSa3 = new float[frames * ch];
            float[] clipHalf = new float[frames * ch];
            for (int i = 0; i < frames; i++) {
                double s = 4.0 * Math.sin(2.0 * Math.PI * 180.0 * i / sr);
                float c = (float) Math.max(-1.0, Math.min(1.0, s));
                clipFull[i * ch] = c;
                clipFull[i * ch + 1] = c;
                clipSa3[i * ch] = c * 0.9635f;
                clipSa3[i * ch + 1] = c * 0.9635f;
                clipHalf[i * ch] = c * 0.50f;
                clipHalf[i * ch + 1] = c * 0.50f;
            }
            File clipFullFile = new File(base, "clip_full.wav");
            File clipSa3File = new File(base, "clip_sa3.wav");
            File clipHalfFile = new File(base, "clip_half.wav");
            AudioLoop.writeWavAtomic(clipFullFile, new AudioLoop.WavData(sr, ch, clipFull));
            AudioLoop.writeWavAtomic(clipSa3File, new AudioLoop.WavData(sr, ch, clipSa3));
            AudioLoop.writeWavAtomic(clipHalfFile, new AudioLoop.WavData(sr, ch, clipHalf));
            check("clipping".equals(AudioJob.checkWav(clipFullFile)) && !AudioJob.validWav(clipFullFile), "full-scale clipping rejected");
            check("clipping".equals(AudioJob.checkWav(clipSa3File)) && !AudioJob.validWav(clipSa3File), "sa3-normalized clipping rejected");
            check("clipping".equals(AudioJob.checkWav(clipHalfFile)) && !AudioJob.validWav(clipHalfFile), "attenuated clipping rejected");

            // 4. Healthy audio accepted: normal tone, soft rain-like signal, and full-scale unclipped sine.
            File healthy = new File(base, "healthy.wav");
            writeToneWav(healthy, 2);
            check(AudioJob.checkWav(healthy) == null && AudioJob.validWav(healthy), "normal tone accepted");

            float[] softRain = new float[frames * ch];
            long rng = 0x9E3779B97F4A7C15L;
            for (int i = 0; i < frames * ch; i++) {
                rng ^= (rng << 13);
                rng ^= (rng >>> 7);
                rng ^= (rng << 17);
                float u = ((int) (rng >>> 40) / (float) (1 << 24)) * 2f - 1f;
                softRain[i] = u * 0.05f;
            }
            File rainFile = new File(base, "soft_rain.wav");
            AudioLoop.writeWavAtomic(rainFile, new AudioLoop.WavData(sr, ch, softRain));
            check(AudioJob.checkWav(rainFile) == null && AudioJob.validWav(rainFile), "soft ambient rain accepted");

            float[] fullSine = new float[frames * ch];
            for (int i = 0; i < frames; i++) {
                float v = 0.94f * (float) Math.sin(2.0 * Math.PI * 220.0 * i / sr);
                fullSine[i * ch] = v;
                fullSine[i * ch + 1] = v;
            }
            File fullSineFile = new File(base, "full_sine.wav");
            AudioLoop.writeWavAtomic(fullSineFile, new AudioLoop.WavData(sr, ch, fullSine));
            check(AudioJob.checkWav(fullSineFile) == null && AudioJob.validWav(fullSineFile), "clean unclipped sine accepted");

            // 5. End-to-end AudioJob rejects broken engine outputs and leaves no file behind.
            for (File badSample : new File[] {silent, dcFile, gpuFile, clipSa3File}) {
                AudioJob.Engine broken = new AudioJob.Engine() {
                    @Override public long open(String d, String v, String b) { return 5L; }
                    @Override public int generate(long h, String pr, float s, long sd, String out, AudioJob.Progress p) {
                        try { Files.copy(badSample.toPath(), new File(out).toPath()); return 0; }
                        catch (IOException e) { return -3; }
                    }
                    @Override public void cancel(long h) {}
                    @Override public void close(long h) {}
                };
                File rejectedOut = new File(base, "job_" + badSample.getName());
                check(!new AudioJob(broken).render("/models", "small-sfx", "cpu", "rain", 2f, 1L, AudioJob.LoopMode.SEAMLESS, rejectedOut, null),
                        "AudioJob rejects " + badSample.getName());
                check(!rejectedOut.exists() && !AudioFiles.partial(rejectedOut).exists(), "AudioJob cleans up " + badSample.getName());
            }
        } finally {
            File[] fs = base.listFiles();
            if (fs != null) for (File f : fs) f.delete();
            base.delete();
        }
    }

    private static void testJob() throws Exception {
        File base = Files.createTempDirectory("audio-job-test").toFile();
        try {
            // 1. Happy path: SEAMLESS loop + progress forwarding + cleanup.
            AtomicInteger closes = new AtomicInteger();
            List<String> steps = new ArrayList<>();
            AudioJob.Engine fake = new AudioJob.Engine() {
                @Override public long open(String dir, String variant, String backend) { return 42L; }
                @Override public int generate(long h, String prompt, float secs, long seed, String outWav, AudioJob.Progress p) {
                    p.step(1, 4);
                    p.step(4, 4);
                    p.step(99, 4); // out of bounds should be ignored
                    try { writeToneWav(new File(outWav), Math.round(secs)); return 0; }
                    catch (IOException e) { return -3; }
                }
                @Override public void cancel(long h) {}
                @Override public void close(long h) { closes.incrementAndGet(); }
            };

            File out1 = new File(base, "out_seamless.wav");
            AudioJob job1 = new AudioJob(fake);
            boolean ok1 = job1.render("/models", "small-sfx", "cpu", "rain", 4f, 7L, AudioJob.LoopMode.SEAMLESS,
                    out1, (d, t) -> steps.add(d + "/" + t));
            check(ok1 && out1.isFile(), "seamless render ok");
            check(closes.get() == 1, "handle closed once");
            check(steps.size() == 2 && "1/4".equals(steps.get(0)) && "4/4".equals(steps.get(1)), "valid progress only");
            AudioLoop.WavData wav1 = AudioLoop.readWav(out1);
            check(wav1.frames == 3 * 44100, "4s -> 3s seamless loop");
            check(Math.abs(wav1.samples[0] - wav1.samples[(wav1.frames - 1) * wav1.channels]) < 0.02f, "loop wrap smooth");
            check(!AudioFiles.partial(out1).exists() && !AudioFiles.loopPartial(out1).exists(), "no temp files left");

            // Existing output refused.
            check(!new AudioJob(fake).render("/models", "small-sfx", "cpu", "rain", 4f, 7L, AudioJob.LoopMode.NONE, out1, null), "refuse overwrite");

            // 2. BEDTIME loop lowers peak <= 0.35.
            File out2 = new File(base, "out_bedtime.wav");
            check(new AudioJob(fake).render("/models", "small-sfx", "cpu", "rain", 4f, 7L, AudioJob.LoopMode.BEDTIME, out2, null), "bedtime render ok");
            AudioLoop.WavData wav2 = AudioLoop.readWav(out2);
            check(AudioLoop.peak(wav2.samples) <= AudioLoop.BEDTIME_PEAK_CAP + 0.005f, "bedtime peak capped");

            // 3. Corrupt WAV rejected and cleaned up.
            AudioJob.Engine badWav = new AudioJob.Engine() {
                @Override public long open(String d, String v, String b) { return 7L; }
                @Override public int generate(long h, String pr, float s, long sd, String out, AudioJob.Progress p) {
                    try (FileOutputStream fo = new FileOutputStream(out)) {
                        fo.write("NOT A WAV FILE AT ALL, JUST JUNK BYTES OVER 44 BYTES LONG!".getBytes(StandardCharsets.UTF_8));
                    } catch (IOException ignored) {}
                    return 0;
                }
                @Override public void cancel(long h) {}
                @Override public void close(long h) {}
            };
            File out3 = new File(base, "bad.wav");
            check(!new AudioJob(badWav).render("/models", "small-sfx", "cpu", "rain", 4f, 1L, AudioJob.LoopMode.NONE, out3, null), "corrupt WAV rejected");
            check(!out3.exists() && !AudioFiles.partial(out3).exists(), "corrupt WAV cleaned up");

            // 4. Stop arriving mid-generate triggers cancel(), closes handle, leaves no output.
            CountDownLatch entered = new CountDownLatch(1);
            CountDownLatch cancelledLatch = new CountDownLatch(1);
            AtomicBoolean cancelled = new AtomicBoolean();
            AtomicBoolean closed = new AtomicBoolean();
            AudioJob.Engine slow = new AudioJob.Engine() {
                @Override public long open(String d, String v, String b) { return 99L; }
                @Override public int generate(long h, String pr, float s, long sd, String out, AudioJob.Progress p) {
                    entered.countDown();
                    try { cancelledLatch.await(); } catch (InterruptedException ignored) {}
                    return 10;
                }
                @Override public void cancel(long h) { cancelled.set(true); cancelledLatch.countDown(); }
                @Override public void close(long h) { closed.set(true); }
            };
            File out4 = new File(base, "cancelled.wav");
            AudioJob job4 = new AudioJob(slow);
            AtomicBoolean res4 = new AtomicBoolean(true);
            Thread t = new Thread(() -> res4.set(job4.render("/models", "small-sfx", "cpu", "rain", 4f, 1L, AudioJob.LoopMode.NONE, out4, null)));
            t.start();
            entered.await();
            job4.stop();
            t.join(5000);
            check(!res4.get() && cancelled.get() && closed.get() && !out4.exists(), "mid-generate cancel clean");

            // 5. Stop before render never calls open().
            AtomicBoolean opened = new AtomicBoolean();
            AudioJob.Engine never = new AudioJob.Engine() {
                @Override public long open(String d, String v, String b) { opened.set(true); return 1L; }
                @Override public int generate(long h, String pr, float s, long sd, String out, AudioJob.Progress p) { return 0; }
                @Override public void cancel(long h) {}
                @Override public void close(long h) {}
            };
            AudioJob job5 = new AudioJob(never);
            job5.stop();
            check(!job5.render("/models", "small-sfx", "cpu", "rain", 4f, 1L, AudioJob.LoopMode.NONE, new File(base, "never.wav"), null) && !opened.get(), "pre-stopped skips open");
        } finally {
            File[] fs = base.listFiles();
            if (fs != null) for (File f : fs) f.delete();
            base.delete();
        }
    }
}
