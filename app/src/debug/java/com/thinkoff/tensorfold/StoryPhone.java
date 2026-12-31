package com.thinkoff.tensorfold;

import android.content.Context;
import android.os.Bundle;
import android.os.SystemClock;
import android.system.ErrnoException;
import android.system.Os;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** The maker's steps on this phone, for one run. Holds the engine from begin() to end(), so no chat can load beside a picture. */
final class StoryPhone implements StoryMaker.Phone {
    /** A picture with a reference takes about two minutes on a warm phone, a sound about half a minute. */
    private static final long PICTURE_MS = 8 * 60_000, SOUND_MS = 3 * 60_000, TURN_MS = 10_000;
    /**
     * For each part of a page, and for the silence between two steps: loading the model, then one step for each 0.16 s of
     * speech. A step takes about half a second on a Mac's processor. How long on this phone was not known when this was
     * written, so there is much room; one that hangs still ends after five minutes.
     */
    private static final long VOICE_MS = 30 * 60_000, VOICE_QUIET_MS = 5 * 60_000;
    /** The longest answer. A plan at all its limits is shorter in English. */
    private static final int ANSWER = 2048;

    private final Context app;
    private static final long CHECK_MS = 120_000;
    private final StoryMedia media;
    private volatile EngineRuns.Exclusive turn;
    private volatile boolean stopped;

    StoryPhone(Context app) {
        this.app = app;
        media = new StoryMedia(app);
    }

    @Override public void check(boolean needsPlan) throws IOException {
        if (BuildConfig.IMAGE_JNI && !klein()) {
            throw new IOException("Download FLUX.2 klein in Settings → Model → Pictures first.");
        }
        if (!needsPlan) return;
        ModelSpec chat = ModelSpec.current(app);
        if (!EngineBridge.ready() || !chat.isQwen4() || chat.bytesOnPhone(app) == 0) {
            throw new IOException("Choose Qwen4 as the chat model first.");
        }
        checked();
    }

    /** The chat screen starts the check when it opens Dreamworld; loading the model takes most of the time. */
    private void checked() throws IOException {
        long until = SystemClock.elapsedRealtime() + CHECK_MS, idle = 0;
        while (!EngineSetup.gpuChecked(app)) {
            if (stopped) return;
            idle = EngineBridge.RUNS.busy() ? 0 : idle + 1;
            if (idle > 15 || SystemClock.elapsedRealtime() > until) {
                throw new IOException("Send one normal chat message first, so the app can check this phone.");
            }
            SystemClock.sleep(200);
        }
    }

    private boolean klein() {
        ModelSpec spec = ImageModels.KLEIN.spec;
        try {
            return !ModelDownloader.isRunning(spec) && ImageModels.ready(spec.dir(app), ModelDownloader.bundledManifest(app, spec));
        } catch (Exception e) {
            return false;
        }
    }

    @Override public void begin() throws IOException {
        long until = SystemClock.elapsedRealtime() + TURN_MS;
        while ((turn = EngineBridge.RUNS.tryExclusive()) == null) {
            if (stopped) return;
            if (SystemClock.elapsedRealtime() > until) throw new IOException("The model is busy. Try again when it’s finished.");
            SystemClock.sleep(200);
        }
        // With the engine held no chat draws, so a media process that is still here belongs to an app that was killed.
        media.gone();
    }

    @Override public String chat(String system, String user, boolean exact) throws IOException {
        byte[] messages;
        try {
            messages = new JSONArray()
                    .put(new JSONObject().put("role", "system").put("content", system))
                    .put(new JSONObject().put("role", "user").put("content", user))
                    .toString().getBytes(StandardCharsets.UTF_8);
        } catch (JSONException impossible) {
            throw new AssertionError(impossible);
        }
        String text = StoryChat.write(turn, EngineSetup.modelPath(app), messages,
                () -> modes(exact), () -> stopped);
        if (stopped) return "";
        if (text != null) return text;
        throw new IOException("The chat model stopped before the story was written. Try again.");
    }

    /**
     * The 2-bit experts of Fast Mode tell flat stories that say their lesson out loud (RedMagic, 30 Dec 2026), so the
     * story is written without them. There the exact model reads 16 tokens a second in 1024-token chunks and writes 7.
     */
    private void modes(boolean exact) {
        EngineSetup.apply(app, !exact && EngineSetup.fastModeOn(app), ANSWER);
        if (!exact || !EngineSetup.npuChipKnown()) return;
        try {
            Os.setenv("TF_VK_PREFILL_CHUNK", "1024", true);
        } catch (ErrnoException ignored) {
            // It is only slower then.
        }
    }

    @Override public void unload() throws IOException {
        if (!turn.unload()) throw new IOException("Chat memory couldn’t be released. Restart the app, then continue.");
    }

    @Override public void picture(int page, String prompt, long seed, StoryMaker.Listener steps) throws IOException {
        Bundle data = new Bundle();
        data.putInt("page", page);
        data.putString("scene", prompt);
        data.putLong("seed", seed);
        media.run(ImageService.class, StoryMedia.IMAGE, ImageService.DRAW, data, PICTURE_MS, steps);
    }

    @Override public boolean hasSound() { return AudioService.model(app) != null; }

    @Override public void sound(int page, String cue, long seed) throws IOException {
        Bundle data = new Bundle();
        data.putInt("page", page);
        data.putString("cue", cue);
        data.putLong("seed", seed);
        media.run(AudioService.class, StoryMedia.AUDIO, AudioService.RENDER, data, SOUND_MS, null);
    }

    @Override public boolean hasVoice() { return VoiceModels.offered(app) && VoiceModels.ready(app); }

    @Override public void voice(StoryVoice.Reading reading, int n, long seed, StoryMaker.Listener steps) throws IOException {
        Bundle data = new Bundle();
        data.putString("book", reading.book());
        data.putInt("page", n);
        data.putLong("seed", seed);
        media.run(VoiceService.class, StoryMedia.VOICE, VoiceService.RECORD, data,
                VOICE_MS * Math.max(1, StoryVoice.parts(reading.text(n)).size()), VOICE_QUIET_MS, steps);
    }

    @Override public void stop() {
        stopped = true;
        EngineRuns.Exclusive held = turn;
        if (held != null) held.abort();
        media.stop();
    }

    @Override public void end() {
        EngineRuns.Exclusive held = turn;
        if (held == null) return;
        if (alone()) {
            held.close();
            return;
        }
        // The next chat message would load its model beside a process that does not end. So the engine stays taken until
        // that one is gone; the person was told to restart the app, or loses only the sounds.
        new Thread(() -> {
            while (!alone()) SystemClock.sleep(1000);
            held.close();
        }, "story-wait").start();
    }

    private boolean alone() {
        try {
            media.gone();
            return true;
        } catch (IOException e) {
            return false;
        }
    }
}
